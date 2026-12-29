"""Execute the real debloat.sh against a fake package manager (no phone/system writes)."""
import json, os, subprocess, tempfile, unittest
from pathlib import Path
ASSET=Path(__file__).resolve().parents[1]/"app/src/main/assets/debloat.sh"
MOCK=r'''#!/usr/bin/python3
import os,sys,json
from pathlib import Path
name=Path(sys.argv[0]).name
args=sys.argv[1:]
path=Path(os.environ["MOCK_STATE"])
state=json.loads(path.read_text())
system=set(state)
def env(key,default=""):return os.environ.get(key,default)
def write():path.write_text(json.dumps(state))
if name=="id":print(env("MOCK_UID","0"))
elif name=="am":print(env("MOCK_USER","0"))
elif name=="settings":print(env("MOCK_IME","com.keyboard.active/.Ime"))
elif name=="cmd":
    if "android.intent.category.HOME" in args:print(env("MOCK_HOME","com.launcher.active/.Home"))
    elif "android.intent.action.DIAL" in args:print("com.dialer.active/.Dial")
    else:print("com.sms.active/.Sms")
elif name=="dumpsys":
    if args[0]=="package":
        p=args[1]
        if p not in state:sys.exit(1)
        print("  userId="+env("MOCK_PACKAGE_UID","10111"))
        print("  flags=[ SYSTEM "+env("MOCK_FLAGS","HAS_CODE")+" ]")
        print("    User 0: ceDataInode=123 installed=true hidden=false suspended=false stopped=false notLaunched=false enabled="+str(state[p]))
    elif args[0]=="device_policy":
        print(env("MOCK_POLICY","Current Device Policy Manager state: none"))
elif name=="pm":
    if args[:2]==["list","packages"]:
        filt=args[-1] if args[-2]!="--user" else ""
        for p in system:
            if filt and filt!="0" and filt not in p:continue
            if "-e" in args and state[p] not in (0,1):continue
            if "-d" in args and state[p] not in (2,3,4):continue
            print("package:"+p)
        if "-s" not in args: print("package:com.external.enabled")
    elif args[0] in ("disable-user","default-state","enable"):
        p=args[-1]
        if p not in state or env("MOCK_PM_FAIL")=="1":sys.exit(1)
        state[p]={"disable-user":3,"default-state":0,"enable":1}[args[0]]
        write(); print("Package "+p+" new state: "+str(state[p]))
    else:sys.exit(1)
'''
class DebloatTest(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.base=Path(self.tmp.name)
        self.state=self.base/"state.json"
        self.original={"com.example.bloat":0,"com.explicit.enabled":1,"com.android.systemui":0,"com.launcher.active":0,"com.keyboard.active":0,"com.dialer.active":0,"com.sms.active":0,"com.already.disabled":3}
        self.state.write_text(json.dumps(self.original))
        bin=self.base/"bin";bin.mkdir();mock=bin/"mock";mock.write_text(MOCK);mock.chmod(0o755)
        for n in ("id","am","settings","cmd","dumpsys","pm"):(bin/n).symlink_to(mock)
        self.env=dict(os.environ,PATH=str(bin)+":/usr/bin:/bin",MOCK_STATE=str(self.state))
    def tearDown(self):self.tmp.cleanup()
    def run_action(self,*args,**kw):
        p=subprocess.run(["sh",str(ASSET),*args],env=dict(self.env,**kw),capture_output=True,text=True,timeout=8)
        return p.returncode,p.stdout+p.stderr
    def check_state(self,p,s):self.assertEqual(json.loads(self.state.read_text())[p],s)
    def block(self,*args,**kw):
        c,o=self.run_action(*args,**kw);self.assertNotEqual(c,0,o);self.check_state("com.example.bloat",0);return o
    def test_scan(self):
        c,o=self.run_action("scan");self.assertEqual(c,0,o);self.assertIn("ROLES_OK=1",o)
        self.assertIn("PKG|com.example.bloat|enabled|0",o);self.assertIn("PKG|com.android.systemui|enabled|1",o)
        self.assertIn("PKG|com.already.disabled|disabled|0",o);self.assertIn("ACTIVE|com.external.enabled",o)
    def test_default_state_reversible(self):
        c,o=self.run_action("inspect","com.example.bloat");self.assertEqual(c,0,o);self.assertIn("STATE=0",o)
        c,o=self.run_action("disable","com.example.bloat","0");self.assertEqual(c,0,o);self.check_state("com.example.bloat",3)
        c,o=self.run_action("restore","com.example.bloat","0");self.assertEqual(c,0,o);self.check_state("com.example.bloat",0)
    def test_explicit_enabled_restored(self):
        c,o=self.run_action("disable","com.explicit.enabled","1");self.assertEqual(c,0,o)
        c,o=self.run_action("restore","com.explicit.enabled","1");self.assertEqual(c,0,o);self.check_state("com.explicit.enabled",1)
    def test_already_restored(self):
        c,o=self.run_action("restore","com.example.bloat","0");self.assertEqual(c,0,o);self.assertIn("already_restored",o)
    def test_wrong_user(self):self.assertIn("usuario principal",self.block("scan",MOCK_USER="10"))
    def test_root_denied(self):self.assertIn("Root no concedido",self.block("scan",MOCK_UID="2000"))
    def test_systemui_protected(self):self.assertIn("protegido",self.block("disable","com.android.systemui","0"))
    def test_active_home_protected(self):self.assertIn("protegido",self.block("disable","com.launcher.active","0"))
    def test_keyboard_protected(self):self.assertIn("protegido",self.block("disable","com.keyboard.active","0"))
    def test_dialer_protected(self):self.assertIn("protegido",self.block("disable","com.dialer.active","0"))
    def test_sms_protected(self):self.assertIn("protegido",self.block("disable","com.sms.active","0"))
    def test_unknown_roles(self):self.assertIn("launcher o teclado",self.block("disable","com.example.bloat","0",MOCK_HOME="No activity found"))
    def test_system_uid_protected(self):self.assertIn("UID reservado",self.block("disable","com.example.bloat","0",MOCK_PACKAGE_UID="1000"))
    def test_persistent_protected(self):self.assertIn("persistente",self.block("disable","com.example.bloat","0",MOCK_FLAGS="PERSISTENT"))
    def test_device_policy_protected(self):self.assertIn("administración",self.block("disable","com.example.bloat","0",MOCK_POLICY="Admin ComponentInfo{com.example.bloat/.Admin}"))
    def test_prior_state_mismatch(self):self.assertIn("estado cambió",self.block("disable","com.example.bloat","1"))
    def test_non_system_package(self):self.assertIn("no es una app de sistema",self.block("disable","com.external.enabled","0"))
    def test_injection_rejected(self):self.assertIn("inválido",self.block("disable","com.example.bloat;echo hacked","0"))
    def test_pm_failure(self):self.assertIn("rechazó",self.block("disable","com.example.bloat","0",MOCK_PM_FAIL="1"))
    def test_restore_conflict(self):
        state=dict(self.original);state["com.example.bloat"]=2;self.state.write_text(json.dumps(state))
        c,o=self.run_action("restore","com.example.bloat","0");self.assertNotEqual(c,0,o);self.assertIn("fuera",o);self.check_state("com.example.bloat",2)
if __name__=="__main__":unittest.main(verbosity=2)
