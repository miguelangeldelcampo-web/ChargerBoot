"""Functional sandbox tests for the real shell asset (no hardware or privileged writes)."""
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

ASSET=Path(__file__).resolve().parents[1]/"app/src/main/assets/control.sh"
MOCK=r'''#!/bin/sh
cmd=${0##*/}
case "$cmd" in
id) printf '%s\n' "${MOCK_UID:-0}";;
getprop)
 case "$1" in
 ro.product.model) echo "${MOCK_MODEL:-SM-A105M}";;
 ro.product.manufacturer) echo samsung;;
 ro.build.version.sdk) echo "${MOCK_SDK:-30}";;
 ro.build.display.id) echo MOCK-FIRMWARE;;
 ro.boot.verifiedbootstate) echo "${MOCK_VERIFIED:-orange}";;
 ro.boot.veritymode) echo "${MOCK_VERITY:-disabled}";;
 ro.boot.vbmeta.device_state) echo unlocked;;
 ro.boot.flash.locked) echo 0;;
 ro.enable_boot_charger_mode) echo "${MOCK_NATIVE:-true}";;
 esac;;
readlink)
 case "$*" in
 /proc/self/ns/mnt) echo mnt:1;;
 /proc/1/ns/mnt) echo "mnt:${MOCK_INIT_NS:-1}";;
 "-f /sys/dev/block/179:1") echo /sys/devices/platform/mmc0/block/mmcblk0/mmcblk0p1;;
 *) /usr/bin/readlink "$@";;
 esac;;
getenforce) echo Enforcing;;
magisk) echo mock;;
chown|sync) exit 0;;
restorecon)
  case "$1" in *zz_migue*) [ "${MOCK_FINAL_LABEL:-ok}" = ok ];; *) [ "${MOCK_LABEL:-ok}" = ok ];; esac;;
ls)
 if [ "$1" = "-Z" ]; then echo "u:object_r:system_file:s0 $2"; else /bin/ls "$@"; fi;;
mount)
 case "$*" in
 *remount,rw*) [ "${MOCK_REMOUNT:-ok}" = ok ] || exit 1
   sed -i 's/ ro / rw /g' "$MOCK_MOUNTS";;
 *remount,ro*) sed -i 's/ rw / ro /g' "$MOCK_MOUNTS";;
 *) exit 1;;
 esac;;
esac
'''
class ControlTest(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.base=Path(self.tmp.name)
        self.root=self.base/"system/etc/init";self.root.mkdir(parents=True)
        self.target=self.root/"zz_migue_charger_boot.rc"
        self.orig=self.root/"stock.rc"
        self.orig.write_text("on charger\n    class_start charger\non property:sys.boot_from_charger_mode=1\n    class_stop charger\n    trigger late-init\n")
        self.original=self.orig.read_bytes()
        self.mount=self.base/"mountinfo";self.set_mount()
        self.mock=self.base/"bin";self.mock.mkdir()
        shim=self.mock/"mock";shim.write_text(MOCK);shim.chmod(0o755)
        for name in ["id","getprop","readlink","getenforce","magisk","chown","sync","restorecon","ls","mount"]:
            (self.mock/name).symlink_to(shim)
        self.env=dict(os.environ,PATH=str(self.mock)+":/usr/bin:/bin",MOCK_MOUNTS=str(self.mount))
        self.script=self.base/"control.sh"
        src=ASSET.read_text().replace("/system/etc/init",str(self.root)).replace("/proc/self/mountinfo",str(self.mount)).replace("/data/local/tmp/.migue-charger-boot-lock",str(self.base/"lock"))
        # Ensure all init inputs are isolated to fixture files.
        src=src.replace("/init.rc /init.*.rc",str(self.base/"init.rc")+" "+str(self.base/"init.*.rc"))
        src=src.replace("/vendor/etc/init",str(self.base/"vendor/etc/init")).replace("/odm/etc/init",str(self.base/"odm/etc/init"))
        self.script.write_text(src)
    def tearDown(self):
        self.assertEqual(self.orig.read_bytes(), self.original)
        self.tmp.cleanup()
    def set_mount(self,fs="ext4",mode="ro",source="/dev/block/mmcblk0p1"):
        self.mount.write_text(f"14 1 179:1 / / {mode} - {fs} {source} {mode}\n")
    def run_action(self,action,**kwargs):
        p=subprocess.run(["sh",str(self.script),action],env=dict(self.env,**kwargs),capture_output=True,text=True,timeout=8)
        return p.returncode,p.stdout+p.stderr
    def assert_block(self,**kwargs):
        code,log=self.run_action("enable",**kwargs);self.assertNotEqual(code,0,log);self.assertFalse(self.target.exists());return log
    def test_read_only_diagnostic(self):
        code,log=self.run_action("diagnose");self.assertEqual(code,0,log);self.assertIn("READY=1",log);self.assertFalse(self.target.exists());self.assertIn(" ro ",self.mount.read_text())
    def test_install_and_restore(self):
        code,log=self.run_action("enable");self.assertEqual(code,0,log)
        self.assertIn("RESULT=enabled",log);self.assertTrue(self.target.exists())
        self.assertIn("setprop sys.boot_from_charger_mode 1",self.target.read_text())
        self.assertEqual(self.target.stat().st_mode & 0o777,0o644)
        self.assertIn(" ro ",self.mount.read_text())
        code,log=self.run_action("enable");self.assertEqual(code,0,log);self.assertIn("already_enabled",log)
        code,log=self.run_action("disable");self.assertEqual(code,0,log);self.assertFalse(self.target.exists());self.assertIn(" ro ",self.mount.read_text())
        code,log=self.run_action("disable");self.assertEqual(code,0,log);self.assertIn("already_disabled",log)
    def test_samsung_a10_dev_root_alias(self):
        self.set_mount(source="/dev/root")
        code,log=self.run_action("diagnose");self.assertEqual(code,0,log);self.assertIn("READY=1",log)
        self.assertIn("ROOT_ALIAS=verified_by_major_minor",log)
        code,log=self.run_action("enable");self.assertEqual(code,0,log);self.assertTrue(self.target.exists())
        code,log=self.run_action("disable");self.assertEqual(code,0,log);self.assertFalse(self.target.exists())
    def test_root_denied(self):self.assertIn("Root no concedido",self.assert_block(MOCK_UID="2000"))
    def test_wrong_model(self):self.assertIn("Modelo distinto",self.assert_block(MOCK_MODEL="SM-G980F"))
    def test_wrong_sdk(self):self.assertIn("API 30",self.assert_block(MOCK_SDK="31"))
    def test_verity_enforcing(self):self.assertIn("Verificación activa",self.assert_block(MOCK_VERITY="enforcing"))
    def test_erofs(self):self.set_mount("erofs");self.assertIn("Sistema no ext4",self.assert_block())
    def test_native_disabled(self):self.assertIn("deshabilita la transición",self.assert_block(MOCK_NATIVE="false"))
    def test_other_namespace(self):self.assertIn("espacio de montaje",self.assert_block(MOCK_INIT_NS="2"))
    def test_missing_transition(self):
        self.orig.write_text("on charger\n    class_start charger\n");self.original=self.orig.read_bytes()
        self.assertIn("No se encontró transición",self.assert_block())
    def test_collision(self):
        self.target.write_text("unrelated")
        code,log=self.run_action("enable");self.assertNotEqual(code,0,log)
        code,log=self.run_action("disable");self.assertNotEqual(code,0,log)
        self.assertEqual(self.target.read_text(),"unrelated")
    def test_remount_failure(self):
        self.assertIn("No se pudo remontar",self.assert_block(MOCK_REMOUNT="fail"))
        self.assertIn(" ro ",self.mount.read_text())
    def test_label_fail(self):
        self.assert_block(MOCK_LABEL="fail");self.assertIn(" ro ",self.mount.read_text())
        self.assertFalse(list(self.root.glob(".migue-charger-boot.*")))
    def test_final_label_rolls_back(self):
        self.assert_block(MOCK_FINAL_LABEL="fail");self.assertIn(" ro ",self.mount.read_text())
        self.assertFalse(list(self.root.glob(".migue-charger-boot.*")))
    def test_existing_rw_mode_preserved(self):
        self.set_mount(mode="rw")
        code,log=self.run_action("enable");self.assertEqual(code,0,log);self.assertIn(" rw ",self.mount.read_text())
        code,log=self.run_action("disable");self.assertEqual(code,0,log);self.assertIn(" rw ",self.mount.read_text())
if __name__=="__main__":unittest.main(verbosity=2)
