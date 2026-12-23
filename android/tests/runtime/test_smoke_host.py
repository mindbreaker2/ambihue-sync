"""Host-side control flow test. No adb, Android emulator, or sockets."""
import contextlib, io, json, subprocess, unittest, urllib.error
from unittest.mock import patch
import smoke
TOKEN="0123456789abcdef0123"
class Response:
    def __init__(self,status,body):self.status=status;self.body=body
    def read(self,_):return self.body
    def __enter__(self):return self
    def __exit__(self,*_):pass
class Fake:
    def __init__(self):self.installed=False;self.running=False;self.screen="";self.mode="ambilight";self.brightness=1;self.ms=300;self.qemu="1";self.device="tv";self.existing=False;self.calls=[];self.http=[]
    def adb(self,cmd,**_):
        assert cmd[:3]==["adb","-s","emulator-5556"]
        self.calls.append(cmd[3:]);c=cmd[3:];out=""
        if c[0]=="install":self.installed=True;out="Success"
        elif c[0]=="uninstall":self.installed=False;out="Success"
        elif c[:2]==["forward","tcp:0"]:out="45678"
        elif c[0]=="forward":pass
        elif c[0]=="shell":
            q=c[1:]
            if q[0]=="getprop":out={"ro.kernel.qemu":self.qemu,"ro.build.characteristics":self.device,"ro.build.version.sdk":"34","sys.boot_completed":"1"}[q[1]]
            elif q[:3]==["pm","list","packages"]:out=f"package:{smoke.PACKAGE}" if self.existing else ""
            elif q[:2]==["am","start"]:self.running=True;self.screen=smoke.ACTIVITY+"MainActivity";out="Status: ok"
            elif q[:2]==["am","force-stop"]:self.running=False
            elif q[:2]==["input","keyevent"]:self.screen=smoke.SETTINGS if q[2]=="KEYCODE_DPAD_CENTER" else smoke.ACTIVITY+"MainActivity"
            elif q[0]=="dumpsys":out="mResumedActivity: "+self.screen
            elif q[0]=="uiautomator":pass
            elif q[0]=="cat":out='<hierarchy><node class="android.webkit.WebView"><node text="Get started"/></node></hierarchy>'
            elif q[0]=="run-as":out=f'<map><string name="web_token">{TOKEN}</string><string name="mode">{self.mode}</string></map>'
            elif q[0] in ("rm","settings"):pass
            else:raise AssertionError(q)
        else:raise AssertionError(c)
        return subprocess.CompletedProcess(cmd,0,out.encode(),b"")
    def open(self,req,timeout=0):
        self.http.append(req.full_url)
        if not self.running:raise OSError("test socket closed")
        path=req.full_url.split(":45678",1)[1]
        if path=="/":return Response(200,b"<html>")
        if req.get_header("X-token")!=TOKEN:raise urllib.error.HTTPError(req.full_url,403,"Forbidden",{},io.BytesIO(b"{}"))
        if path=="/api/settings":
            j=json.loads(req.data);self.mode=j["mode"];self.brightness=j["brightness"];self.ms=j["smoothingMs"]
            return Response(200,b'{"ok":true}')
        if path=="/api/state":return Response(200,json.dumps(dict(ok=True,ready=False,mode=self.mode,brightness=self.brightness,smoothingMs=self.ms,status="IDLE")).encode())
        raise AssertionError(path)
class Tests(unittest.TestCase):
    def execute(self,fake,variant="debug",serial="emulator-5556"):
        with patch("sys.argv",["smoke.py","--serial",serial,"--variant",variant,"--apk","synthetic.apk"]),patch.object(smoke.subprocess,"run",fake.adb),patch.object(smoke.urllib.request,"build_opener",return_value=fake),contextlib.redirect_stdout(io.StringIO()):
            smoke.main()
    def test_debug(self):
        f=Fake();self.execute(f);self.assertEqual(f.mode,"off");self.assertFalse(f.installed);self.assertFalse(f.running)
    def test_release(self):
        f=Fake();self.execute(f,"release");self.assertFalse(any("run-as" in c for c in f.calls));self.assertEqual(f.mode,"ambilight");self.assertFalse(f.installed)
    def test_reject_physical(self):
        f=Fake();f.qemu="0"
        with self.assertRaises(AssertionError):self.execute(f)
        self.assertFalse(any(c[0]=="install" for c in f.calls))
    def test_reject_non_tv(self):
        f=Fake();f.device="phone"
        with self.assertRaises(AssertionError):self.execute(f)
    def test_reject_existing(self):
        f=Fake();f.existing=True
        with self.assertRaises(AssertionError):self.execute(f)
        self.assertFalse(any(c[0] in ("install","uninstall") for c in f.calls))
    def test_reject_serial(self):
        f=Fake()
        with self.assertRaises(RuntimeError):self.execute(f,serial="physical-device")
        self.assertEqual(f.calls,[])
if __name__=="__main__":unittest.main()
