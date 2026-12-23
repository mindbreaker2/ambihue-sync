#!/usr/bin/env python3
"""Read-only baseline checks of exact historical APK on dedicated Android TV."""
import argparse, hashlib, http.client, ipaddress, json, pathlib, re, subprocess, time, urllib.error, urllib.request, xml.etree.ElementTree as ET
PACKAGE="io.github.doc_clemens.ambihue"
MAIN=PACKAGE+"/.MainActivity"
VERSION="0.8.3-homekit"
SHA256="0bcae394aa6dc1f37c2a6354f3049b86c42a3efcd2d00b07ce910f139714e38b"
DEVICE_XML="/data/local/tmp/ambihue-legacy-smoke.xml"
class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,*a,**kw): return None
def check(ok,label):
    if not ok: raise AssertionError(label)
    print("PASS:",label,flush=True)
def retry(f,label,timeout=45):
    deadline=time.monotonic()+timeout
    while time.monotonic()<deadline:
        try:
            v=f()
            if v:return v
        except (OSError,ValueError,RuntimeError,ET.ParseError,subprocess.TimeoutExpired,http.client.HTTPException):pass
        time.sleep(1)
    raise AssertionError(label)
def digest(path):
    h=hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda:f.read(1024*1024),b""):h.update(chunk)
    return h.hexdigest()
def screen_flags(text):
    # Match the historical title and labelled eight-digit code, not any digits.
    # OCR may spell the middle dot as a period or substitute different dashes.
    lines=[" ".join(x.split()) for x in text.splitlines()]
    title=any(x in ("Welcome","Willkommen","Bienvenue") for x in lines)
    pattern=r"(?:HomeKit|Maison)\s*[·.:'’•]?\s*Code\s*[:.]?\s*[0-9]{3}[-–—][0-9]{2}[-–—][0-9]{3}"
    pin=any(re.search(pattern,x,re.I) for x in lines)
    started=any(re.fullmatch(pattern,x,re.I) for x in lines)
    return title,pin,started

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("--serial",required=True)
    parser.add_argument("--apk",required=True,type=pathlib.Path)
    args=parser.parse_args()
    check(digest(args.apk)==SHA256,"exact public historical APK SHA-256")
    if not re.fullmatch(r"emulator-[0-9]+",args.serial):raise RuntimeError("Only dedicated emulator")
    def adb(*cmd,timeout=30):
        p=subprocess.run(["adb","-s",args.serial,*cmd],capture_output=True,timeout=timeout)
        if p.returncode:raise RuntimeError("ADB operation failed: "+cmd[0])
        return p.stdout.decode(errors="replace").strip()
    def shell(*cmd):return adb("shell",*cmd)
    check(shell("getprop","ro.kernel.qemu")=="1","dedicated emulator")
    # TV system images may report generic ro.build.characteristics. Require an actual
    # Android television/Leanback capability instead of relying on that build label.
    tv_features = set(shell("pm", "list", "features").splitlines())
    check(bool(tv_features & {"feature:android.hardware.type.television", "feature:android.software.leanback", "feature:android.software.leanback_only"}), "Android TV image (TV/Leanback feature)")
    check(shell("getprop","ro.build.version.sdk")=="36","Android API 36")
    check(shell("getprop","ro.product.cpu.abi")=="x86_64","official x86_64 image")
    check(shell("getprop","sys.boot_completed")=="1","Android boot complete")
    check(f"package:{PACKAGE}" not in shell("pm","list","packages",PACKAGE).splitlines(),"clean emulator install target")
    installed=False;port=None
    def get(path):
        op=urllib.request.build_opener(urllib.request.ProxyHandler({}),NoRedirect())
        # GET only, exact local forwarded port; no credentials or real network.
        assert path in ("/","/api/state")
        try:
            with op.open(f"http://127.0.0.1:{port}"+path,timeout=4) as resp:return resp.status,resp.read(262144)
        except urllib.error.HTTPError as e:return e.code,e.read(262144)
    def state():
        code,raw=get("/api/state")
        if code!=200:raise RuntimeError("local state unavailable")
        v=json.loads(raw)
        if v.get("ok") is not True:raise RuntimeError("local state unavailable")
        return v
    def launch():
        out=shell("am","start","-W","-n",MAIN)
        check("Status: ok" in out,"native main activity launched")
    def foreground():
        out=shell("dumpsys","activity","activities")
        return any(PACKAGE in ln and "MainActivity" in ln and ("mResumedActivity" in ln or "topResumedActivity" in ln) for ln in out.splitlines())
    # Bounded diagnostics: never emit the PIN, setup URL, XML, screenshots or raw logs.
    dashboard_observation={"dump":"not-run"}
    def dashboard():
        dashboard_observation.clear()
        dashboard_observation["dump"]="requested"
        try:
            # Remove a stale file before every dump. Retain no artifact.
            shell("rm","-f",DEVICE_XML)
            dump=shell("uiautomator","dump",DEVICE_XML)
            dashboard_observation["dump"]="success" if "dumped" in dump.lower() else "unconfirmed"
            root=ET.fromstring(shell("cat",DEVICE_XML))
        except (RuntimeError,ET.ParseError,subprocess.TimeoutExpired):
            dashboard_observation["dump"]="unavailable"
            raise
        finally:shell("rm","-f",DEVICE_XML)
        nodes=list(root.iter("node"))
        labels=[n.attrib.get(k,"") for n in nodes for k in ("text","content-desc")]
        # PIN is private emulator data and never printed or retained as an artifact.
        setup,pin,started=screen_flags("\n".join(labels))
        qr=any(n.attrib.get("class")=="android.widget.ImageView" for n in nodes) or any("QR" in s for s in labels)
        # Some television images expose view geometry but omit visible text from
        # accessibility. Fall back to OCR of an actual emulator screenshot;
        # screenshot/PIN/URL are kept solely in RAM and never printed/uploaded.
        ocr_ok=False
        if not (setup and pin and started):
            try:
                capture=subprocess.run(["adb","-s",args.serial,"exec-out","screencap","-p"],capture_output=True,timeout=10)
                if capture.returncode==0 and capture.stdout.startswith(b"\x89PNG\r\n\x1a\n") and len(capture.stdout)<16*1024*1024:
                    ocr=subprocess.run(["tesseract","stdin","stdout","--psm","11"],input=capture.stdout,capture_output=True,timeout=15)
                    if ocr.returncode==0:
                        t,p,st=screen_flags(ocr.stdout.decode(errors="replace"));ocr_ok=True
                        # Require one source to show both title and PIN. Never
                        # manufacture success by combining unrelated screens.
                        if t and p:setup,pin,started=t,p,st
            except (OSError,subprocess.TimeoutExpired):pass
        dashboard_observation.update(
            nodes=len(nodes), own_nodes=sum(n.attrib.get("package")==PACKAGE for n in nodes),
            setup_title=setup, no_network=any(s in ("No network","Kein Netzwerk") for s in labels),
            pin_present=pin, pin_label_waiting=pin and not started,
            qr_image_nodes=sum(n.attrib.get("class")=="android.widget.ImageView" for n in nodes),
            qr_description=any("QR" in s for s in labels),ocr_observed=ocr_ok,
        )
        return setup,pin,started,qr
    def listener():
        # Legacy HAP binds a non-loopback emulator IP; adb forward to loopback
        # can falsely report failure. Inspect actual device listener instead.
        try:
            out=shell("ss","-ltn")
            if any(len(ln.split())>=5 and ln.split()[0]=="LISTEN" and ln.split()[3].endswith(":51827") for ln in out.splitlines()):return True
        except RuntimeError:pass
        # Fallback if Android denies socket list access. Only the emulator's
        # own RFC1918 addresses, only a TCP connect on exact HAP port.
        try:
            out=shell("ip","-4","-o","addr","show","scope","global")
            for candidate in re.findall(r"\binet ([0-9.]+)/[0-9]+",out):
                ip=ipaddress.IPv4Address(candidate)
                if ip not in ipaddress.IPv4Network("10.0.2.0/24"):continue
                try:shell("toybox","nc","-z","-w","2",str(ip),"51827");return True
                except RuntimeError:pass
        except (RuntimeError,ValueError):pass
        return False
    try:
        # Only disposable hosted emulator global settings are changed.
        for key in ("window_animation_scale","transition_animation_scale","animator_duration_scale"):shell("settings","put","global",key,"0")
        check("Success" in adb("install",str(args.apk),timeout=120),"exact release APK installed")
        installed=True
        port=int(adb("forward","tcp:0","tcp:8099"))
        launch()
        retry(foreground,"native dashboard foreground")
        retry(lambda:get("/")[0]==200,"web settings service started")
        code,body=get("/")
        check(code==200 and b"AmbiHue Sync" in body and b'api("settings"' in body and b"Welcome" in body,"historical QR/phone configuration page served")
        before=retry(state,"state endpoint available")
        check(before.get("version")==VERSION,"installed API version matches historical APK")
        check(before.get("ready") is False and before.get("huePaired") is False and before.get("tvPaired") is False,"fresh test profile unpaired")
        print("KNOWN SECURITY DEFECT: historical /api/state returns 200 without authentication; emulator only",flush=True)
        try:
            retry(lambda:all((lambda d:(d[0],d[1],d[3]))(dashboard())),"actual native welcome / QR image / HomeKit PIN label")
        except AssertionError:
            print("REDACTED NATIVE CHECK:",json.dumps(dashboard_observation,sort_keys=True),flush=True)
            print("REDACTED HAP TCP LISTENER:",listener(),flush=True)
            # Classify fixed app log phrases, not the contents (may include private data).
            try:
                raw=shell("logcat","-d","-t","500","-s","AmbiHue")
                print("REDACTED HOMEKIT STATUS:",json.dumps({
                    "starting":"HomeKit server starting" in raw,
                    "startup_failed":"HomeKit startup failed" in raw,
                    "library_unavailable":"HomeKit library unavailable" in raw,
                    "no_address":"No local network address" in raw,
                },sort_keys=True),flush=True)
            except RuntimeError:print("REDACTED HOMEKIT STATUS: unavailable",flush=True)
            raise
        check(True,"actual native welcome / QR image / HomeKit PIN label (redacted)")
        retry(lambda:dashboard()[2],"HomeKit label still waiting (startup not verified)",60)
        check(True,"HomeKit dashboard reports started (not pairing proof)")
        # If shell lacks socket visibility, do not claim independent HAP verification.
        retry(listener,"HAP TCP listener 51827 not observed; startup verification failed",45)
        check(True,"HAP TCP listener observed on emulator (not mDNS/pairing proof)")
        shell("am","force-stop",PACKAGE)
        def stopped():
            try:get("/");return False
            except (OSError,ValueError,http.client.HTTPException):return True
        retry(stopped,"web listener did not close on force-stop")
        check(True,"web listener closed on emulator force-stop")
        launch()
        retry(lambda:get("/")[0]==200,"web listener did not restart")
        retry(lambda:dashboard()[2],"HomeKit startup not observed after restart",60)
        retry(listener,"HAP listener not observed after restart")
        check(state().get("version")==VERSION,"same baseline survived process restart")
        check(True,"HomeKit indicator and HAP listener recovered on emulator")
    finally:
        if port:adb("forward","--remove",f"tcp:{port}")
        if installed:shell("am","force-stop",PACKAGE);adb("uninstall",PACKAGE)
        shell("rm","-f",DEVICE_XML)
    print("LEGACY APK EMULATOR BASELINE PASSED; NOT PHYSICAL SYNC OR HOMEKIT PAIRING",flush=True)
if __name__=="__main__":
    try:main()
    except Exception as e:
        print("FAIL:",str(e) if isinstance(e,AssertionError) else type(e).__name__,flush=True)
        raise SystemExit(1) from None
