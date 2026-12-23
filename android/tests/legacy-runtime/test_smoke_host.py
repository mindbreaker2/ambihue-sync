"""Synthetic host checks only: no files, ADB, network or actual emulator."""
import contextlib, io, json, struct, subprocess, unittest
from unittest.mock import patch
import smoke
class R:
    status=200
    def __init__(self,body):self.body=body
    def read(self,_):return self.body
    def __enter__(self):return self
    def __exit__(self,*_):pass
SYNTHETIC_PNG=b"\x89PNG\r\n\x1a\n\x00\x00\x00\x0dIHDR"+struct.pack(">II",1920,1080)+b"\x00"*9
class Fake:
    def __init__(self):self.installed=False;self.running=False;self.calls=[];self.http=[];self.qemu="1";self.device="tv";self.existing=False;self.abi="x86_64";self.size="1920x1080";self.density="320";self.config="en-rUS-ldltr-sw540dp-w960dp-h540dp-xlarge-long-land-television-xhdpi-dpad"
    def adb(self,cmd,**_):
        assert cmd[:3]==["adb","-s","emulator-5556"]
        self.calls.append(cmd[3:]);c=cmd[3:];out=""
        if c[0]=="install":self.installed=True;out="Success"
        elif c[0]=="uninstall":self.installed=False;out="Success"
        elif c[:2]==["forward","tcp:0"]:out="45678"
        elif c[0]=="forward":pass
        elif c==["exec-out","screencap","-p"]:return subprocess.CompletedProcess(cmd,0,SYNTHETIC_PNG,b"")
        elif c[0]=="shell":
            q=c[1:]
            if q[0]=="getprop":out={"ro.kernel.qemu":self.qemu,"ro.build.characteristics":self.device,"ro.build.version.sdk":"36","ro.product.cpu.abi":self.abi,"sys.boot_completed":"1"}[q[1]]
            elif q[:3]==["pm","list","features"]:out="feature:android.software.leanback" if self.device=="tv" else "feature:android.hardware.touchscreen"
            elif q==["wm","size"]:out="Physical size: "+self.size
            elif q==["wm","density"]:out="Physical density: "+self.density
            elif q==["am","get-config"]:out="config: "+self.config
            elif q[:3]==["pm","list","packages"]:out=f"package:{smoke.PACKAGE}" if self.existing else ""
            elif q[:2]==["am","start"]:self.running=True;out="Status: ok"
            elif q[:2]==["am","force-stop"]:self.running=False
            elif q[0]=="dumpsys":out="mResumedActivity: "+smoke.PACKAGE+"/.MainActivity"
            elif q[0]=="uiautomator":pass
            elif q[0]=="cat":out='<hierarchy><node text="Welcome"/><node text="HomeKit · Code 012-34-567"/><node text="Scan QR code"/></hierarchy>'
            elif q[0]=="ss":out="LISTEN 0 128 10.0.2.15:51827 0.0.0.0:*"
            elif q[0] in ("rm","settings","logcat"):pass
            else:raise AssertionError(q)
        else:raise AssertionError(c)
        return subprocess.CompletedProcess(cmd,0,out.encode(),b"")
    def open(self,url,timeout=0):
        self.http.append(url)
        if not self.running:raise OSError()
        if url.endswith("/api/state"):return R(json.dumps(dict(ok=True,version=smoke.VERSION,ready=False,huePaired=False,tvPaired=False)).encode())
        return R(b'AmbiHue Sync Welcome api("settings"')
class Tests(unittest.TestCase):
    def go(self,f,digest=smoke.SHA256,serial="emulator-5556"):
        buf=io.StringIO()
        with patch("sys.argv",["smoke.py","--serial",serial,"--apk","synthetic.apk"]),patch.object(smoke,"digest",return_value=digest),patch.object(smoke.subprocess,"run",f.adb),patch.object(smoke.urllib.request,"build_opener",return_value=f),contextlib.redirect_stdout(buf):
            smoke.main()
        return buf.getvalue()
    def test_baseline(self):
        f=Fake();out=self.go(f);self.assertFalse(f.installed);self.assertFalse(f.running)
        self.assertIn("BASELINE PASSED",out);self.assertIn("KNOWN SECURITY DEFECT",out);self.assertNotIn("012-34-567",out)
        self.assertTrue(all(u in ("http://127.0.0.1:45678/","http://127.0.0.1:45678/api/state") for u in f.http))
        self.assertFalse(any("run-as" in c for c in f.calls))
    def test_screen_flags(self):
        self.assertEqual(smoke.screen_flags("Welcome\nHomeKit · Code 012-34-567"),(True,True,True))
        self.assertEqual(smoke.screen_flags("Bienvenue\nMaison . Code 012–34–567 en attente"),(True,True,False))
        self.assertEqual(smoke.screen_flags("No network\n012-34-567"),(False,False,False))
        self.assertEqual(smoke.screen_flags("Welcome\nHomeKit · Code —"),(True,False,False))
    def test_private_ocr_fallback(self):
        f=Fake()
        original=f.adb
        def dispatch(cmd,**kwargs):
            if cmd[0]=="tesseract":
                self.assertTrue(kwargs["input"].startswith(b"\x89PNG"))
                return subprocess.CompletedProcess(cmd,0,b"Welcome\nHomeKit . Code 012-34-567",b"")
            if cmd[3:]==["exec-out","screencap","-p"]:
                return subprocess.CompletedProcess(cmd,0,SYNTHETIC_PNG,b"")
            if cmd[3:5]==["shell","cat"]:
                return subprocess.CompletedProcess(cmd,0,b'<hierarchy><node class="android.widget.ImageView"/></hierarchy>',b"")
            return original(cmd,**kwargs)
        f.adb=dispatch
        out=self.go(f)
        self.assertIn("BASELINE PASSED",out)
        self.assertNotIn("012-34-567",out)
    def test_checksum(self):
        f=Fake()
        with self.assertRaises(AssertionError):self.go(f,digest="0"*64)
        self.assertEqual(f.calls,[])
    def test_serial(self):
        f=Fake()
        with self.assertRaises(RuntimeError):self.go(f,serial="physical-device")
        self.assertEqual(f.calls,[])
    def test_physical(self):
        f=Fake();f.qemu="0"
        with self.assertRaises(AssertionError):self.go(f)
    def test_non_tv(self):
        f=Fake();f.device="phone"
        with self.assertRaises(AssertionError):self.go(f)
    def test_wrong_abi(self):
        f=Fake();f.abi="x86"
        with self.assertRaises(AssertionError):self.go(f)
    def test_tv_geometry_parser(self):
        self.assertEqual(smoke.effective_wm("Physical size: 1080x1920\nOverride size: 1920x1080","size")[1],"1920x1080")
        self.assertEqual(smoke.effective_wm("Physical density: 320","density")[1],"320")
        with self.assertRaises(ValueError):smoke.effective_wm("Override size: 1920x1080","size")
        with self.assertRaises(ValueError):smoke.effective_wm("Physical density: 320\nPhysical density: 160","density")
        self.assertEqual(smoke.wa_config("config: sw540dp-w960dp-h540dp-land-television-xhdpi-dpad"),{"landscape":True,"television":True,"navigation":"dpad","width_dp":960,"height_dp":540})
        self.assertEqual(smoke.png_dimensions(SYNTHETIC_PNG),(1920,1080))
        with self.assertRaises(ValueError):smoke.png_dimensions(b"not png")
    def test_wrong_resolution(self):
        f=Fake();f.size="1080x1920"
        with self.assertRaises(AssertionError):self.go(f)
        self.assertFalse(any(c[0]=="install" for c in f.calls))
    def test_wrong_density(self):
        f=Fake();f.density="480"
        with self.assertRaises(AssertionError):self.go(f)
        self.assertFalse(any(c[0]=="install" for c in f.calls))
    def test_wrong_config(self):
        f=Fake();f.config="sw540dp-w540dp-h960dp-port-normal-xhdpi"
        with self.assertRaises(AssertionError):self.go(f)
        self.assertFalse(any(c[0]=="install" for c in f.calls))
    def test_wrong_frame_size(self):
        f=Fake();original=f.adb
        def dispatch(cmd,**kwargs):
            if cmd[3:]==["exec-out","screencap","-p"]:
                png=SYNTHETIC_PNG[:16]+struct.pack(">II",1080,1920)+SYNTHETIC_PNG[24:]
                return subprocess.CompletedProcess(cmd,0,png,b"")
            return original(cmd,**kwargs)
        f.adb=dispatch
        def once(func,label,timeout=45):
            result=func()
            if not result:raise AssertionError(label)
            return result
        with patch.object(smoke,"retry",side_effect=once):
            with self.assertRaisesRegex(AssertionError,"actual native welcome"):self.go(f)
        self.assertFalse(f.installed)
    def test_existing(self):
        f=Fake();f.existing=True
        with self.assertRaises(AssertionError):self.go(f)
        self.assertFalse(any(c[0] in ("install","uninstall") for c in f.calls))
if __name__=="__main__":unittest.main()
