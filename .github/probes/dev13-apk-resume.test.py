import importlib.util,pathlib,unittest
path=pathlib.Path(__file__).with_name('dev13-apk-resume.py');spec=importlib.util.spec_from_file_location('resume',path);resume=importlib.util.module_from_spec(spec);spec.loader.exec_module(resume)
class Boundary(unittest.TestCase):
 def test_only_evidence_and_ci_changes_can_reuse_prior_application_checks(self):
  self.assertTrue(resume.source_changes_allowed(['docs/v3.2/assessment.md','.github/workflows/recovery.yml','RESUME_INSTRUCTIONS.md']))
  for name in ['server/src/foo.ts','native/runtime.cpp','android/app/build.gradle','data/science.json','package-lock.json','scripts/ci-v32-build.sh']:
   self.assertFalse(resume.source_changes_allowed([name]),name)
 def test_only_completed_checks_removed_real_packaging_and_verification_preserved(self):
  original=(resume.ROOT/'scripts/ci-v32-build.sh').read_text();modified=resume.reuse_script(original)
  for command in resume.SKIP:self.assertNotIn(command,modified)
  for required in ['npm ci','npm run android:sync',':app:assembleDebug','apksigner','zipalign','llvm-readelf','restore-engineering-debug.py','ENGINEERING_DEBUG_CERTIFICATE_PIN_MISMATCH']:
   self.assertIn(required,modified)
 def test_missing_or_duplicate_boundary_refuses_skip(self):
  original=(resume.ROOT/'scripts/ci-v32-build.sh').read_text()
  for invalid in [original.replace(resume.SKIP[0],''),original+'\n'+resume.SKIP[0]]:
   with self.assertRaisesRegex(RuntimeError,'CHECK_BOUNDARY_NOT_UNIQUE'):resume.reuse_script(invalid)
if __name__=='__main__':unittest.main(verbosity=2)
