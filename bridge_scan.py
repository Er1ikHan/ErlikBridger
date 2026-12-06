#!/usr/bin/env python3
"""Read local mod metadata without executing or modifying mod JARs."""
import argparse
import hashlib
import json
import sys
import tomllib
import zipfile
from pathlib import Path

MAX_METADATA_BYTES = 2 * 1024 * 1024
METADATA = {'fabric': 'fabric.mod.json', 'forge': 'META-INF/mods.toml', 'neoforge': 'META-INF/neoforge.mods.toml'}
BUILTINS = {'minecraft', 'java', 'fabricloader', 'forge', 'neoforge'}


def read_metadata(zf, filename):
    info = zf.getinfo(filename)
    if info.file_size > MAX_METADATA_BYTES:
        raise ValueError(f'{filename}: metadata 2 MiB sınırını aşıyor')
    with zf.open(info) as src:
        data = src.read(MAX_METADATA_BYTES + 1)
    if len(data) > MAX_METADATA_BYTES:
        raise ValueError(f'{filename}: metadata 2 MiB sınırını aşıyor')
    return data.decode('utf-8-sig')


def inspect_jar(path):
    path = Path(path)
    result = {'file': path.name, 'sha256': '', 'metadata': [], 'errors': [], 'features': {}, 'missing_required_dependencies': []}
    try:
        with path.open('rb') as stream:
            result['sha256'] = hashlib.file_digest(stream, 'sha256').hexdigest()
        with zipfile.ZipFile(path) as zf:
            names = set(zf.namelist())
            result['features'] = {'class_files': sum(n.endswith('.class') for n in names),
                'embedded_jars': sum(n.lower().endswith('.jar') for n in names),
                'mixin_configs': sorted(n for n in names if 'mixin' in n.lower() and n.endswith('.json')),
                'access_widener_files': sorted(n for n in names if n.endswith('.accesswidener')),
                'access_transformer': 'META-INF/accesstransformer.cfg' in names}
            for loader, filename in METADATA.items():
                if filename not in names: continue
                try:
                    raw = read_metadata(zf, filename)
                    metadata = json.loads(raw) if loader == 'fabric' else tomllib.loads(raw)
                    if not isinstance(metadata, dict): raise ValueError('metadata bir nesne değil')
                    if loader == 'fabric':
                        dependencies = [{'id': k, 'range': v, 'required': True} for k, v in metadata.get('depends', {}).items()]
                        mods = [{'id': metadata.get('id'), 'name': metadata.get('name'), 'version': metadata.get('version')}]
                    else:
                        mods = [{'id': m.get('modId'), 'name': m.get('displayName'), 'version': m.get('version')} for m in metadata.get('mods', [])]
                        dependencies = []
                        for mod_id, deps in metadata.get('dependencies', {}).items():
                            for dep in deps:
                                dependencies.append({'owner': mod_id, 'id': dep.get('modId'), 'range': dep.get('versionRange'),
                                  'required': dep.get('type', 'required' if dep.get('mandatory', False) else 'optional') == 'required', 'side': dep.get('side')})
                    result['metadata'].append({'loader': loader, 'file': filename, 'mods': mods, 'dependencies': dependencies})
                except (ValueError, TypeError, AttributeError, KeyError, UnicodeError) as exc:
                    result['errors'].append(f'{filename}: okunamadı: {exc}')
            if not result['metadata'] and not result['errors']:
                result['errors'].append('Desteklenen mod metadata dosyası bulunamadı')
    except (OSError, zipfile.BadZipFile, RuntimeError) as exc:
        result['errors'].append(f'JAR okunamadı: {exc}')
    return result


def inspect_files(paths):
    result = [inspect_jar(p) for p in paths]
    available = {str(mod['id']) for r in result for meta in r['metadata'] for mod in meta['mods'] if mod.get('id')}
    for r in result:
        # Embedded jars are not scanned: absence from this input list is not proof of a missing dependency.
        candidates = set()
        for meta in r['metadata']:
            for d in meta['dependencies']:
                mod_id = d.get('id')
                if d.get('required') and mod_id and mod_id not in BUILTINS and mod_id not in available:
                    candidates.add(mod_id)
        r['missing_required_dependencies'] = sorted(candidates)
    return result


def triage_verification_report(path):
    """Classify Retromod verification.txt missing symbol entries into actionable 26.3 buckets."""
    optional_tokens = (
        'mezz.jei', 'snownee.jade', 'com.terraformersmc.modmenu', 'me.shedaniel.rei',
        'dev.emi.emi', 'top.theillusivec4.curios', 'io.wispforest.accessories',
        'net.irisshaders', 'net.caffeinemc.mods.sodium', 'com.simibubi.create'
    )
    bridge_covered_tokens = (
        'WorldRenderEvents', 'FuelRegistry', 'FuelValueEvents', 'EndExtraction',
        'AfterBlockOutlineExtraction', 'BlockPos.getCenter', 'Vec3i.getCenter',
        'LivingEntity.knockback', 'AxeItem', 'ShovelItem', 'HoeItem',
        'SurfaceRules', 'PushReaction', 'PoseStack.mulPose'
    )
    counts = {
        'optional_integration': [],
        'self_mixin_synthetic': [],
        'fabric_injected_interface': [],
        'renderpearl_move': [],
        'bridge_covered': [],
        'core_26_3_gap': [],
    }
    for raw in Path(path).read_text(encoding='utf-8-sig', errors='replace').splitlines():
        line = raw.strip()
        if not line.startswith('- '):
            continue
        item = line[2:]
        if any(tok in item for tok in optional_tokens):
            counts['optional_integration'].append(item)
        elif '$' in item and ('$' in item.split('(')[0].split('.')[-1] or 'carminite$' in item):
            counts['self_mixin_synthetic'].append(item)
        elif any(tok in item for tok in ('getAttached', 'setAttached', 'hasAttached', 'removeAttached', '.getData()', '.setData()', '.clearExtraData()')):
            counts['fabric_injected_interface'].append(item)
        elif 'com.mojang.blaze3d.' in item or 'com.mojang.renderpearl.' in item:
            counts['renderpearl_move'].append(item)
        elif any(tok in item for tok in bridge_covered_tokens):
            counts['bridge_covered'].append(item)
        else:
            counts['core_26_3_gap'].append(item)
    return {
        'report': str(path),
        'total_issues': sum(len(v) for v in counts.values()),
        'counts': {k: len(v) for k, v in counts.items()},
        'samples': {k: v[:10] for k, v in counts.items() if v},
    }


def main(argv=None):
    parser = argparse.ArgumentParser(description='JAR metadata ön incelemesi ve Retromod rapor sınıflandırıcısı.')
    parser.add_argument('paths', nargs='*', type=Path, help='JAR dosyaları veya JAR içeren klasörler')
    parser.add_argument('--triage', type=Path, help='Retromod verification.txt dosyasını kategorilere ayır')
    parser.add_argument('--json', action='store_true', help='Makinece okunabilir JSON çıktı')
    args = parser.parse_args(argv)
    if args.triage is not None:
        summary = triage_verification_report(args.triage)
        if args.json:
            print(json.dumps(summary, ensure_ascii=False, indent=2))
        else:
            print(f"Rapor: {summary['report']} | Toplam bulgu: {summary['total_issues']}")
            for key, count in summary['counts'].items():
                print(f"  {key}: {count}")
        return 0
    if not args.paths:
        parser.error('En az bir JAR/klasör veya --triage raporu verin')
    paths = []
    for p in args.paths:
        if p.is_dir(): paths.extend(sorted(p.glob('*.jar')))
        else: paths.append(p)
    if not paths:
        parser.error('Hiç JAR bulunamadı')
    rows = inspect_files(paths)
    if args.json:
        print(json.dumps({'target': 'Fabric 26.3', 'note': 'Metadata tespiti; çalışma garantisi değildir. İç içe JAR bağımlılıkları ve sürüm aralıkları çözülmedi.', 'mods': rows}, ensure_ascii=False, indent=2))
    else:
        print('Hedef: Fabric 26.3 | Yalnızca metadata; çalışma testi değil\n')
        for row in rows:
            print(row['file'])
            for meta in row['metadata']:
                print('  metadata:', meta['loader'], '| modlar:', ', '.join(str(m.get('id') or '?') for m in meta['mods']))
                for d in meta['dependencies']:
                    if d.get('id') == 'minecraft': print('  belirtilen Minecraft aralığı:', d.get('range'))
            print('  mixin:', len(row['features'].get('mixin_configs', [])), '| gömülü JAR:', row['features'].get('embedded_jars', 0))
            if len(row['metadata']) > 1: print('  Uyarı: Birden fazla loader metadata dosyası var; bu tek başına destek kanıtı değildir.')
            if row['missing_required_dependencies']: print('  Girdi dosyalarında bulunmayan zorunlu bağımlılık adayları:', ', '.join(row['missing_required_dependencies']))
            for error in row['errors']: print('  HATA:', error)
            print()
        print('Not: Gömülü JAR içeriği, bağımlılık sürümleri ve oyun içi davranış doğrulanmadı.')
    return 1 if any(r['errors'] for r in rows) else 0

if __name__ == '__main__':
    sys.exit(main())
