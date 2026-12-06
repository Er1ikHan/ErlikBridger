import json
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from bridge_scan import inspect_files, inspect_jar, triage_verification_report, MAX_METADATA_BYTES

class ScannerTests(unittest.TestCase):
    def setUp(self): self.tmp = tempfile.TemporaryDirectory(); self.base = Path(self.tmp.name)
    def tearDown(self): self.tmp.cleanup()
    def jar(self, name, files):
        p = self.base / name
        with zipfile.ZipFile(p, 'w') as z:
            for k, v in files.items(): z.writestr(k, v)
        return p
    def test_fabric_and_toml_are_reported_separately(self):
        p = self.jar('mod.jar', {'fabric.mod.json':json.dumps({'id':'test','depends':{'minecraft':'1.20.1'}}), 'META-INF/mods.toml':'[[mods]]\nmodId="test"\n'})
        r = inspect_jar(p)
        self.assertEqual([m['loader'] for m in r['metadata']], ['fabric','forge'])
        self.assertFalse(r['errors'])
    def test_neoforge_missing_required_not_optional(self):
        p = self.jar('mod.jar', {'META-INF/neoforge.mods.toml':'[[mods]]\nmodId="test"\n[[dependencies.test]]\nmodId="lib"\ntype="required"\n[[dependencies.test]]\nmodId="optional"\ntype="optional"\n'})
        lib = self.jar('lib.jar', {'fabric.mod.json':'{"id":"lib"}'})
        self.assertEqual(inspect_files([p])[0]['missing_required_dependencies'], ['lib'])
        self.assertEqual(inspect_files([p, lib])[0]['missing_required_dependencies'], [])
    def test_oversized_metadata(self):
        p = self.jar('large.jar', {'fabric.mod.json':'x' * (MAX_METADATA_BYTES+1)})
        self.assertTrue(inspect_jar(p)['errors'])
    def test_invalid_jar(self):
        p = self.base / 'broken.jar'; p.write_text('no')
        self.assertTrue(inspect_jar(p)['errors'])
    def test_forge_mandatory_and_optional(self):
        p = self.jar('mod.jar', {'META-INF/mods.toml':'[[mods]]\nmodId="test"\n[[dependencies.test]]\nmodId="library"\nmandatory=true\n'})
        self.assertEqual(inspect_files([p])[0]['missing_required_dependencies'], ['library'])
    def test_triage_verification_report_classifies_known_buckets(self):
        report = self.base / 'verification.txt'
        report.write_text('\n'.join([
            '  - mezz.jei.api.IModPlugin not found in MC 26.3',
            '  - net.minecraft.server.level.ServerLevel.carminite$getPartEntityMap() not found in MC 26.3',
            '  - net.minecraft.world.entity.projectile.ThrowableProjectile.getAttachedOrCreate() not found in MC 26.3',
            '  - com.mojang.blaze3d.vertex.MeshData$DrawState.mode() not found in MC 26.3',
            '  - net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents$EndExtraction not found in MC 26.3',
            '  - net.minecraft.client.renderer.DynamicUniforms not found in MC 26.3',
        ]), encoding='utf-8')
        triage = triage_verification_report(report)
        self.assertEqual(triage['total_issues'], 6)
        self.assertEqual(triage['counts'], {
            'optional_integration': 1,
            'self_mixin_synthetic': 1,
            'fabric_injected_interface': 1,
            'renderpearl_move': 1,
            'bridge_covered': 1,
            'core_26_3_gap': 1,
        })

if __name__ == '__main__': unittest.main()
