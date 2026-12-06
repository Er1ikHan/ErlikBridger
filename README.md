# ErlikBridger — Minecraft 26.3 Fabric Compatibility Bridge

**Developer:** `Er1ikHan` · **License:** [MIT](LICENSE) · **Modrinth:** [ErlikBridger](https://modrinth.com/mod/erlikbridger) · **Artifact:** `ErlikBridger-0.1.0+26.3.jar`

---

## English

### Overview
**ErlikBridger** (`mc_bridge`) is a zero-restart, plain-JAR compatibility bridge that lets legacy **Fabric, Forge, and NeoForge mods (`1.16.5 – 26.2`)** run on **Minecraft 26.3 (Fabric)** without requiring a JVM `-javaagent`.

### Requirements
- **Minecraft:** `26.3`
- **Mod Loader:** Fabric Loader `>= 0.20.0`
- **Dependencies:** Fabric API (`fabric-api`)
- **Java:** Java `25+`

### Installation
1. Install **Fabric Loader (`>= 0.20.0`)** and **Fabric API** on **Minecraft 26.3**.
2. Drop `ErlikBridger-0.1.0+26.3.jar` into your `mods/` folder.
3. Place legacy Fabric, Forge, and NeoForge mod JARs (`1.16.5 – 26.2`) into **`mods/erlik-mods/`** (created automatically on first launch).
4. Launch the game normally—no `-javaagent` JVM flag or manual restart is needed. `ErlikBridger` converts staged mods cleanly into `mods/.mc-bridge-cache/` without modifying native 26.3 mods in `mods/`.

> *(Optional)* For older Fabric mods using legacy intermediary mappings (`1.16.5 – 1.21.11`), place Tiny v2 `.tiny` mapping files inside `config/mc-bridge/mappings/` (or use the bundled intermediary table).

### Key Capabilities
- **Metadata & Manifest Synthesis (`ModMetadataRewriter`, `MiniJson`, `MiniToml`):** Relaxes legacy `fabric.mod.json` constraints (`minecraft`, `fabricloader`, `java`) and synthesizes `fabric.mod.json` for Forge/NeoForge mods from `META-INF/mods.toml`, `neoforge.mods.toml`, and `@Mod` annotations.
- **Bytecode, Mixin & AccessWidener Rewriting (`ClassTransformPipeline`, `MixinAndWidenerRewriter`):** Remaps classes, methods, fields, Mixin refmaps, `.accesswidener` / `.classtweaker`, and embedded Jar-in-Jar dependencies (`META-INF/jars/`, `META-INF/jarjar/`) onto MC 26.3 signatures.
- **Forge / NeoForge Lifecycle & EventBus Shims (`io.github.mcbridge.shim.forge`):** Supports `@Mod`, `DeferredRegister`, `IEventBus`, `@SubscribeEvent`, configs, networking payloads, capabilities, and `DataPackRegistryEvent` / `ServerLifecycleEvent` hooks.
- **Worldgen, Rendering & Datapack Upgraders (`LegacyWorldgenAndDataBridge`, `LegacyClientShims`, `DatapackJsonUpgrader`):** Bridges `EntityRenderState`, `SubmitNodeCollector`, `ModelLayerLocation`, legacy `HumanoidModel` fields, `DensityFunction` sampling, biome climate/surface injection, and legacy datapack/asset schemas.
- **Python Pre-Analysis CLI (`bridge_scan.py`, `probe.py`):** Optional Python `3.11+` tools for inspecting mod JAR metadata and triaging compatibility reports.

### Building from Source
Requires **Java 25**:

```bash
cd bridge-mod
.\gradlew.bat build
```

Built mod JAR: `bridge-mod/build/libs/ErlikBridger-0.1.0+26.3.jar`

Python unit tests:

```bash
python -m unittest discover -s tests -v
```

---

## Türkçe

### Genel Bakış
**ErlikBridger** (`mc_bridge`), `mods/erlik-mods/` klasörüne bırakılan eski sürüm **Fabric, Forge ve NeoForge modlarını (`1.16.5 – 26.2`)** JVM `-javaagent` gerektirmeden ve yeniden başlatma istemeden **Minecraft 26.3 (Fabric)** üzerinde çalıştıran uyumluluk köprüsüdür.

### Gereksinimler
- **Minecraft:** `26.3`
- **Mod Yükleyici:** Fabric Loader `>= 0.20.0`
- **Zorunlu Bağımlılık:** Fabric API (`fabric-api`)
- **Java:** Java `25+`

### Kurulum
1. **Minecraft 26.3** profilinize **Fabric Loader (`>= 0.20.0`)** ve **Fabric API** kurun.
2. `ErlikBridger-0.1.0+26.3.jar` dosyasını `mods/` klasörüne koyun.
3. Eski Fabric, Forge veya NeoForge mod JAR'larını **`mods/erlik-mods/`** klasörüne atın (ilk açılışta otomatik oluşturulur).
4. Oyunu normal şekilde başlatın; `-javaagent` bayrağı gerekmez. `ErlikBridger`, `mods/` dizinindeki yerel 26.3 modlarına dokunmaz; yalnızca `mods/erlik-mods/` altındaki modları `mods/.mc-bridge-cache/` altında 26.3 uyumlu biçime dönüştürüp yükler.

> *(İsteğe bağlı)* Eski intermediary (`class_*`/`method_*`) eşlemeleri kullanan çok eski Fabric modları için Tiny v2 `.tiny` dosyalarını `config/mc-bridge/mappings/` klasörüne ekleyebilirsiniz.

### Başlıca Özellikler
- **Metadata & Manifest Sentezi (`ModMetadataRewriter`, `MiniJson`, `MiniToml`):** Eski `fabric.mod.json` sürüm kısıtlarını esnetir; Forge/NeoForge `mods.toml` / `neoforge.mods.toml` ve `@Mod` anotasyonlarından otomatik `fabric.mod.json` üretir.
- **Bytecode, Mixin & AccessWidener Dönüşümü (`ClassTransformPipeline`, `MixinAndWidenerRewriter`):** Sınıf/metot/alan çağrılarını, Mixin refmap dosyalarını, `.accesswidener` / `.classtweaker` tanımlarını ve gömülü `Jar-in-Jar` paketlerini MC 26.3 imzalarına dönüştürür.
- **Forge / NeoForge Yaşam Döngüsü ve EventBus Köprüleri (`io.github.mcbridge.shim.forge`):** `@Mod`, `DeferredRegister`, `IEventBus`, `@SubscribeEvent`, yapılandırma, ağ paketleri, yetenekler (capabilities) ve yaşam döngüsü olaylarını destekler.
- **Dünya Üretimi, Çizim ve Datapack Yükselticileri (`LegacyWorldgenAndDataBridge`, `LegacyClientShims`, `DatapackJsonUpgrader`):** `EntityRenderState`, `SubmitNodeCollector`, model katmanları, `DensityFunction` örneklemesi, biyom/yüzey kuralları ve datapack şemalarını 26.3'e uyarlar.
- **Python Ön-Analiz Araçları (`bridge_scan.py`, `probe.py`):** Mod JAR meta verilerini ve uyumluluk çıktılarını incelemek için Python `3.11+` yardımcıları sunar.

### Kaynaktan Derleme
**Java 25** gerektirir:

```bash
cd bridge-mod
.\gradlew.bat build
```

Çıktı dosyası: `bridge-mod/build/libs/ErlikBridger-0.1.0+26.3.jar`

Python testleri:

```bash
python -m unittest discover -s tests -v
```

---

## License / Lisans
Licensed under the [MIT License](LICENSE). Third-party mod JARs are not distributed in this repository.
