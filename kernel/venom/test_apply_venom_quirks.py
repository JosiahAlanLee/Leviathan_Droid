#!/usr/bin/env python3
import contextlib
import importlib.util
import io
from pathlib import Path
import subprocess
import tempfile
import unittest

HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("apply_venom_quirks", HERE/"apply_venom_quirks.py")
v = importlib.util.module_from_spec(spec)
spec.loader.exec_module(v)

def git(root, *args):
    return subprocess.check_output(["git","-C",str(root),*args],text=True)

def preimage(diff):
    return "\n".join(line[1:] for line in diff.splitlines() if line.startswith(" "))+"\n"

def source(index):
    if index == 0:
        return ("static const struct usb_audio_quirk_flags_table quirk_flags_table[] = {\n"
                "\tDEVICE_FLG(0x0763, 0x2030, /* M-Audio Fast Track C400 */\n"
                +preimage(v.C_PATCH)+"\t\t   QUIRK_FLAG_IGNORE_CTL_ERROR),\n};\n")
    return "{\n\tQUIRK_DRIVER_INFO {\n\t\tQUIRK_DATA_COMPOSITE {\n\t\t\tQUIRK_COMPOSITE_END\n"+preimage(v.H_PATCH)+"\tUSB_DEVICE(0x07cf, 0x6801),\n},\n"

class TestBackport(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.root=Path(self.tmp.name)
        git(self.root,"init","-q")
        git(self.root,"config","user.name","Fixture")
        git(self.root,"config","user.email","fixture@example.invalid")
        for i,f in enumerate(v.PATHS):
            p=self.root/f
            p.parent.mkdir(parents=True,exist_ok=True)
            p.write_text(source(i))
        git(self.root,"add",".")
        git(self.root,"commit","-qm","fixture")
    def tearDown(self):
        self.tmp.cleanup()
    def run_cli(self,*args):
        out,err=io.StringIO(),io.StringIO()
        with contextlib.redirect_stdout(out),contextlib.redirect_stderr(err):
            rc=v.main(["--repo",str(self.root),*args])
        return rc,out.getvalue()+err.getvalue()
    def apply_one(self,i):
        v.git(self.root,"apply","-",data=v.PATCHES[i])
        git(self.root,"add",".")
        git(self.root,"commit","-qm","one upstream fix")
    def snapshot(self):
        return [p.read_bytes() for p in (self.root/f for f in v.PATHS)],git(self.root,"status","--porcelain"),git(self.root,"rev-parse","HEAD")
    def test_clean_both_and_idempotence(self):
        before=self.snapshot()
        self.assertEqual(self.run_cli("--verify")[0],1)
        rc,out=self.run_cli("--check")
        self.assertEqual(rc,0,out)
        self.assertIn("APPLICABLE (not installed)",out)
        self.assertEqual(before,self.snapshot())
        rc,out=self.run_cli()
        self.assertEqual(rc,0,out)
        self.assertEqual(self.run_cli("--verify")[0],0)
        self.assertCountEqual(git(self.root,"diff","--numstat").splitlines(),["2\t0\tsound/usb/quirks.c","22\t0\tsound/usb/quirks-table.h"])
        self.assertEqual(git(self.root,"diff","--cached"),"")
        self.assertEqual(git(self.root,"rev-parse","HEAD"),before[2])
        after=self.snapshot()
        self.assertEqual(self.run_cli()[0],0)
        self.assertEqual(self.snapshot(),after)
    def test_one_each(self):
        for i in (0,1):
            with self.subTest(i=i):
                git(self.root,"reset","--hard","HEAD")
                # start from pristine fixture for each subcase
                first=git(self.root,"rev-list","--max-parents=0","HEAD").strip()
                git(self.root,"reset","--hard",first)
                self.apply_one(i)
                before=(self.root/v.PATHS[i]).read_bytes()
                rc,out=self.run_cli("--no-commit")
                self.assertEqual(rc,0,out)
                self.assertEqual((self.root/v.PATHS[i]).read_bytes(),before)
                self.assertEqual(self.run_cli("--verify")[0],0)
                self.assertEqual(git(self.root,"diff","--name-only").strip(),v.PATHS[1-i])
    def test_comment_not_presence(self):
        for i in (0,1):
            p=self.root/v.PATHS[i]
            p.write_text(p.read_text()+"\n/* 0x0763, 0x2084 */\n")
        self.assertEqual(self.run_cli("--verify")[0],1)
        rc,out=self.run_cli("--check")
        self.assertEqual(rc,0,out)
        self.assertIn("MISSING",out)
    def test_partial_flags(self):
        self.apply_one(0)
        p=self.root/v.PATHS[0]
        p.write_text(p.read_text().replace("QUIRK_FLAG_GET_SAMPLE_RATE | QUIRK_FLAG_DISABLE_AUTOSUSPEND","QUIRK_FLAG_GET_SAMPLE_RATE"))
        before=self.snapshot()
        self.assertNotEqual(self.run_cli("--check")[0],0)
        self.assertNotEqual(self.run_cli()[0],0)
        self.assertEqual(before,self.snapshot())
    def test_wrong_interface(self):
        self.apply_one(1)
        p=self.root/v.PATHS[1]
        p.write_text(p.read_text().replace("QUIRK_DATA_IGNORE(0)","QUIRK_DATA_IGNORE(1)"))
        self.assertNotEqual(self.run_cli("--verify")[0],0)
        self.assertNotEqual(self.run_cli()[0],0)
    def test_duplicate(self):
        self.apply_one(0)
        p=self.root/v.PATHS[0]
        p.write_text(p.read_text()+v.added(v.C_PATCH))
        self.assertNotEqual(self.run_cli("--check")[0],0)
    def test_disabled(self):
        self.apply_one(0)
        p=self.root/v.PATHS[0]
        text=p.read_text()
        block=v.added(v.C_PATCH)
        p.write_text(text.replace(block,"#if 0\n"+block+"\n#endif"))
        self.assertNotEqual(self.run_cli("--check")[0],0)
    def test_dirty_and_staged(self):
        p=self.root/"unrelated"
        p.write_text("user change")
        git(self.root,"add","unrelated")
        before=self.snapshot()
        self.assertNotEqual(self.run_cli()[0],0)
        self.assertEqual(before,self.snapshot())
        self.assertEqual(self.run_cli("--check")[0],0)
    def test_missing_anchor_is_atomic(self):
        p=self.root/v.PATHS[1]
        p.write_text(p.read_text().replace("/* Casio devices */","/* moved */"))
        git(self.root,"add",".")
        git(self.root,"commit","-qm","different context")
        before=self.snapshot()
        self.assertNotEqual(self.run_cli()[0],0)
        self.assertEqual(before,self.snapshot())
    def test_wrong_patch(self):
        with tempfile.TemporaryDirectory() as d:
            p=Path(d)/"modified.patch"
            p.write_text(v.C_PATCH)
            before=self.snapshot()
            self.assertNotEqual(self.run_cli("--patch",str(p))[0],0)
            self.assertEqual(before,self.snapshot())
    def test_git_operation_in_progress(self):
        (self.root/".git"/"MERGE_HEAD").write_text(git(self.root,"rev-parse","HEAD"))
        before=self.snapshot()
        self.assertNotEqual(self.run_cli()[0],0)
        self.assertEqual(before,self.snapshot())
    def test_whitespace_and_comments(self):
        self.apply_one(0)
        self.apply_one(1)
        p=self.root/v.PATHS[0]
        p.write_text(p.read_text().replace("0x0763, 0x2084","0X0763 , /* device */ 0X2084"))
        self.assertEqual(self.run_cli("--verify")[0],0)

if __name__=="__main__":
    unittest.main(verbosity=2)
