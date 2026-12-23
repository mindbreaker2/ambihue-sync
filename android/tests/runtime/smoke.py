#!/usr/bin/env python3
"""Actual installed Android TV APK smoke; refuses physical/non-TV devices."""
import argparse, http.client, json, pathlib, re, subprocess, time, urllib.error, urllib.request, xml.etree.ElementTree as ET
PACKAGE="io.github.doc_clemens.ambihue.tristan"
ACTIVITY="io.github.doc_clemens.ambihue."
MAIN=PACKAGE+"/"+ACTIVITY+"MainActivity"
SETTINGS=ACTIVITY+"SettingsActivity"
DEVICE_XML="/data/local/tmp/ambihue-smoke.xml"
class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs): return None
def check(ok, label):
    if not ok: raise AssertionError(label)
    print("PASS:", label, flush=True)
def retry(f, label, timeout=30):
    end=time.monotonic()+timeout
    while time.monotonic()<end:
        try:
            v=f()
            if v: return v
        except (OSError,ValueError,RuntimeError,ET.ParseError,subprocess.TimeoutExpired): pass
        time.sleep(1)
    raise AssertionError(label)
def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("--serial",required=True)
    parser.add_argument("--apk",required=True,type=pathlib.Path)
    parser.add_argument("--variant",choices=("debug","release"),required=True)
    args=parser.parse_args()
    if not re.fullmatch(r"emulator-[0-9]+",args.serial): raise RuntimeError("Only a dedicated emulator is allowed")
    def adb(*cmd, timeout=30):
        p=subprocess.run(["adb","-s",args.serial,*cmd],capture_output=True,timeout=timeout)
        if p.returncode: raise RuntimeError("ADB operation failed: "+cmd[0])
        return p.stdout.decode(errors="replace").strip()
    def shell(*cmd): return adb("shell",*cmd)
    check(shell("getprop","ro.kernel.qemu")=="1","dedicated emulator")
    check("tv" in shell("getprop","ro.build.characteristics").split(",") or "television" in shell("getprop","ro.build.characteristics").split(","),"Android TV image")
    check(shell("getprop","ro.build.version.sdk")=="34","Android API 34")
    check(shell("getprop","sys.boot_completed")=="1","emulator booted")
    # Refuse existing installation, never uninstall or wipe somebody's data.
    check(f"package:{PACKAGE}" not in shell("pm","list","packages",PACKAGE).splitlines(),"clean install target")
    installed=False; port=None
    def request(path,token=None,payload=None):
        headers={} if token is None else {"X-Token":token}
        data=None
        if payload is not None:
            data=json.dumps(payload).encode();headers["Content-Type"]="application/json"
        r=urllib.request.Request(f"http://127.0.0.1:{port}"+path,data=data,headers=headers)
        op=urllib.request.build_opener(urllib.request.ProxyHandler({}),NoRedirect())
        try:
            with op.open(r,timeout=4) as resp: return resp.status, resp.read(262144)
        except urllib.error.HTTPError as e: return e.code,e.read(262144)
    def state(token):
        code,raw=request("/api/state",token)
        if code!=200: raise RuntimeError("state unavailable")
        v=json.loads(raw)
        if v.get("ok") is not True: raise RuntimeError("state unavailable")
        return v
    def launch():
        out=shell("am","start","-W","-n",MAIN)
        check("Status: ok" in out,"native main activity launched")
    def foreground(name):
        out=shell("dumpsys","activity","activities")
        return any(name in ln and ("mResumedActivity" in ln or "topResumedActivity" in ln) for ln in out.splitlines())
    def ui_tree():
        shell("uiautomator","dump",DEVICE_XML)
        return ET.fromstring(shell("cat",DEVICE_XML))
    def web_loaded():
        tree=ui_tree()
        # Real WebView accessibility tree, not HTTP-only/DOM mocks.
        nodes=list(tree.iter("node"))
        return any(n.attrib.get("class")=="android.webkit.WebView" for n in nodes) and any(
            any(n.attrib.get(k) in ("Get started","Los geht’s","Commencer","C’est parti","Bienvenue","Welcome","Willkommen") for k in ("text","content-desc")) for n in nodes)
    try:
        # Keep test-only changes scoped to ephemeral emulator.
        for key in ("window_animation_scale","transition_animation_scale","animator_duration_scale"):
            shell("settings","put","global",key,"0")
        check("Success" in adb("install",str(args.apk),timeout=120),"APK installed")
        installed=True
        port=int(adb("forward","tcp:0","tcp:8100"))
        launch()
        retry(lambda:foreground(ACTIVITY+"MainActivity"),"main foreground")
        retry(lambda:request("/")[0]==200,"web listener started")
        check(request("/api/state")[0]==403,"anonymous API refused")
        check(request("/api/state","wrong-synthetic-token")[0]==403,"incorrect token refused")
        check(request("/api/settings","wrong-synthetic-token",{"mode":"off"})[0]==403,"unauthenticated mutation refused")
        shell("input","keyevent","KEYCODE_DPAD_CENTER")
        retry(lambda:foreground(SETTINGS),"D-pad opened native SettingsActivity")
        check(True,"D-pad opened native SettingsActivity")
        retry(web_loaded,"real WebView setup page accessible",45)
        check(True,"real WebView loaded authenticated setup page")
        shell("input","keyevent","KEYCODE_BACK")
        retry(lambda:foreground(ACTIVITY+"MainActivity"),"remote back returned to dashboard")
        check(True,"remote back returned to native dashboard")
        if args.variant=="debug":
            # Only the test install owner may read its disposable generated token.
            def get_token():
                raw=shell("run-as",PACKAGE,"cat","shared_prefs/ambihue.xml")
                n=ET.fromstring(raw).find("string[@name='web_token']")
                return n.text if n is not None and re.fullmatch(r"[a-f0-9]{20}",n.text or '') else None
            token=retry(get_token,"test-only token initialized")
            before=state(token)
            check(before.get("ready") is False,"fresh test profile not paired")
            check(before.get("mode")=="ambilight","unauthorized write had no effect")
            code,raw=request("/api/settings",token,{"mode":"off","brightness":0.55,"smoothingMs":220})
            check(code==200 and json.loads(raw).get("ok") is True,"authenticated config mutation")
            after=state(token)
            check(after.get("mode")=="off" and abs(after.get("brightness",0)-.55)<.001 and after.get("smoothingMs")==220,"new settings applied")
            # Verify write persisted before intentionally stopping the process.
            def persisted():
                root=ET.fromstring(shell("run-as",PACKAGE,"cat","shared_prefs/ambihue.xml"))
                node=root.find("string[@name='mode']")
                return node is not None and node.text=="off"
            retry(persisted,"SharedPreferences persisted")
        shell("am","force-stop",PACKAGE)
        def stopped():
            try: request("/"); return False
            except (OSError,ValueError,http.client.HTTPException): return True
        retry(stopped,"service stopped with package")
        check(True,"force-stop closed web endpoint")
        launch()
        retry(lambda:request("/")[0]==200,"web endpoint restarted")
        if args.variant=="debug":
            after=state(token)
            check(after.get("mode")=="off" and abs(after.get("brightness",0)-.55)<.001 and after.get("smoothingMs")==220,"settings and token persisted across process restart")
            retry(lambda:state(token).get("status")=="IDLE","off mode not syncing")
            check(True,"off mode not syncing")
        check(request("/api/state")[0]==403,"authentication still enforced after restart")
    finally:
        if port: adb("forward","--remove",f"tcp:{port}")
        if installed: shell("am","force-stop",PACKAGE);adb("uninstall",PACKAGE)
        shell("rm","-f",DEVICE_XML)
    print("ANDROID TV RUNTIME SMOKE PASSED:",args.variant,flush=True)
if __name__=="__main__":
    try: main()
    except Exception as e:
        # Never print token, response contents, prefs, raw dumps or screenshots.
        print("FAIL:",str(e) if isinstance(e,AssertionError) else type(e).__name__,flush=True)
        raise SystemExit(1) from None
