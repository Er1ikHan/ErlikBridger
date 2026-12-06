# ErlikBridger — Minecraft 26.3 Fabric Uyumluluk Köprüsü (`minecraft-bridge`)

Bu depo hem Python ön-analiz/sınıflandırma araçlarını (`bridge_scan.py`, `probe.py`) hem de **Minecraft 26.3 / Fabric Loader 0.20.1 / Fabric API 0.166.2+26.3** hedefleyen kurulabilir Fabric modunu (`bridge-mod/`) içerir.

## Modül Yapısı

### 1. Python Ön-Analiz ve Doğrulama Sınıflandırıcısı
Python 3.11+ gerekir; ek paket gerekmez.

```bash
python bridge_scan.py path/to/mods/
python bridge_scan.py mod1.jar mod2.jar --json > rapor.json
python bridge_scan.py --triage test-report-official-twilight/verification.txt
python -m unittest discover -s tests -v
```

`--triage` bayrağı `probe.py` / Retromod `verification.txt` çıktılarını kategorilere (`bridge_covered`, `renderpearl_move`, `optional_integration`, `self_mixin_synthetic`, `fabric_injected_interface`, `core_26_3_gap`) ayırır.

### 2. Minecraft 26.3 Fabric Köprü Modu (`ErlikBridger` — `bridge-mod/`)

**Geliştirici:** `Er1ikHan` · **Çıktı Modu:** `ErlikBridger-0.1.0+26.3.jar`  
**Düz Mod JAR'ı Kurulumu (JVM `-javaagent` Gerektirmez):**
1. Minecraft `26.3` + **Fabric Loader `>=0.20.0`** + **Fabric API (`0.166.2+26.3`)** + **Java 25** profilinin `mods/` klasörüne `ErlikBridger-0.1.0+26.3.jar` dosyasını atın.
2. **Hem eski sürüm Fabric (`1.16.5–26.2`) hem de Forge/NeoForge (`1.16.5–26.2`) modlarının tamamını** tek klasör olarak **`mods/erlik-mods/`** içine atın (ilk açılışta otomatik oluşturulur).
3. `ErlikBridger`, **doğrudan `mods/` dizinindeki diğer mod JAR'larına asla dokunmaz/incelemez**; yalnızca `mods/erlik-mods/` altındaki modları `mods/.mc-bridge-cache/` altında 26.3 uyumlu biçime dönüştürüp yükler.
4. **(İsteğe bağlı) `1.16.5–1.21.11` intermediary eşlemeleri:** Eski intermediary (`class_*`/`method_*`) kullanan modlar için Tiny v2 `.tiny` dosyasını `config/mc-bridge/mappings/` (veya `config/mc_bridge/`) klasörüne bırakabilirsiniz.

**Desteklenen Başlıca Köprüler ve Dönüşümler (`bridge-mod/`):**
- **Metadata & Manifest (`ModMetadataRewriter`, `MiniJson`, `MiniToml`):** Eski `fabric.mod.json` içindeki `minecraft` (`1.16.5`–`26.2` dize/dizi/aralıkları), `fabricloader`, `java` üst sınırları (`"17"`, `>=8 <22` vb.) ve `fabric -> fabric-api` ID'sini esnetir; `META-INF/mods.toml` / `neoforge.mods.toml` + `@Mod` anotasyonlarından `fabric.mod.json` sentezler.
- **Bytecode, Mixin & Jar-in-Jar (`ClassTransformPipeline`, `SafeFrameClassWriter`, `MixinAndWidenerRewriter`):** `COMPUTE_FRAMES` hatası verirse `COMPUTE_MAXS` + `EXPAND_FRAMES` geri dönüşünü kullanır; `ResourceLocation -> Identifier`, `Registry.get -> getValue`, `FriendlyByteBuf.write/readResourceLocation -> write/readIdentifier`, `InventoryMenu.BLOCK_ATLAS -> TextureAtlas.LOCATION_BLOCKS`, RenderPearl (`blaze3d -> renderpearl`), Authlib 10, `SurfaceRules -> MaterialRules`, 1.16.5 MCP temel paket adları, kaldırılmış `AxeItem`/`ShovelItem`/`HoeItem`, `WorldRenderEvents`, `LevelRenderEvents`, `FuelRegistry`, Mixin refmap / `.accesswidener` / `.classtweaker` ve gömülü `META-INF/jars/*.jar` + `META-INF/jarjar/*.jar` dosyalarını dönüştürür.
- **Forge/NeoForge Yaşam Döngüsü ve EventBus Şimleri (`io.github.mcbridge.shim.forge`):** Zero-arg + `(IEventBus, ModContainer, Dist)` `@Mod` kurucuları, `FMLJavaModLoadingContext.get().getModEventBus()`, `MinecraftForge.EVENT_BUS` / `NeoForge.EVENT_BUS`, `@SubscribeEvent`, `ModList.get().isLoaded(...)` ve `FMLEnvironment` / `Dist` köprüleri.

## Derleme ve Test (`bridge-mod`)

Java 25 (ve Gradle 9.8.1 wrapper) gerektirir:

```bash
cd bridge-mod
.\gradlew.bat build
```

Çıktı JAR dosyası: `bridge-mod/build/libs/ErlikBridger-0.1.0+26.3.jar`.

> [!NOTE]
> Otomatik Python (**11/11 `unittest`**) ve Gradle/JUnit 5 doğrulamalarıyla birlikte eski Fabric/Forge/NeoForge modlarını Minecraft 26.3 Fabric üzerinde çalıştırmak için geliştirilmektedir. Depo: [GitHub — Er1ikHan/ErlikBridger](https://github.com/Er1ikHan/ErlikBridger) · [Modrinth — ErlikBridger](https://modrinth.com/mod/erlikbridger)

## Önceki Analiz Notları (Tarayıcı)

Dosyalar değiştirilmez veya çalıştırılmaz. JAR içeriği dışarı açılmaz. Tarayıcı Fabric, Forge ve NeoForge metadata dosyalarını, tanımlı mod kimliklerini, Minecraft sürüm kısıtını, bağımlılıkları, mixin dosyalarını ve gömülü JAR sayısını raporlar. Birden fazla metadata olması tüm yükleyicilerde çalışacağı anlamına gelmez. Bağımlılık karşılaştırması yalnızca taranan dosyaların mod kimlikleriyle yapılır; gömülü JAR’lar taranmaz, sürüm aralıkları veya platform eşleşmesi çözülmez. Bu yüzden eksik bağımlılık adayları kesin sonuç değildir. Minecraft/Java/yükleyici bağımlılıkları kurulu varsayılmaz; aday listesi dışında bırakılır. Hatalı dosyada çıkış kodu 1’dir.

## Sonraki çalışmalar

- Retromod'un Fabric 26.3 dönüşüm hattını doğrula: yalnızca kendi uyumluluk alanında.
- Kilt 26.1.2 geliştirme dalını incele ve 26.3'e taşıma için API/mixin farklarını çıkar.
- Yükleyici keşfinin Fabric'in erken sürüm kontrolünden önce nasıl çalışacağını tasarla; doğrudan mods/ hedefine henüz ulaşılmış değil.
- İki dönüşüm sırası ve sınıf yükleme/mixin etkileşimini deneysel olarak test et. Retromod ile Kilt'in birlikte çalıştığı varsayılmaz.
- Bağımlılık ağacını ve platform/sürüm kısıtlarını çöz; gerçek oyun testlerini, yeni dünyada ve yedek alarak yap.

## Kaynak ve lisans notu

- Retromod: https://github.com/Bownlux/Retromod — MIT; incelenen commit `5dda8cb46844b4aff311973722b23b768616cbd5`.
- Kilt: https://github.com/KiltMC/Kilt — LGPL-2.1; incelenen 26.1.x commit `058538c64e135048e079d9438306a8df90925d33`. Modifiye edilmiş Kilt'in dağıtımında ilgili lisans yükümlülükleri ve üçüncü taraf lisansları ayrıca incelenecek.
- Bu araç yukarıdaki projelerin kodunu içermez. Test edilen üçüncü taraf mod JAR'ları bu pakette bulunmaz.

## Yalıtılmış gerçek mod kontrolü

Bu test için kendi kaynaklarından edinilmiş Retromod CLI (snapshot.4) ve Mojang 26.3 client JAR'ı gerekir. Bu paket bu dosyaları içermez. Retromod CLI dosyası Retromod kaynak projesinin `-all.jar` dosyasıdır ve oyun `mods/` klasörüne kurulmak için tasarlanmamıştır.

```bash
python probe.py --mod twilightforest-fabric-26.1.2-4.9.823.jar \
  --cli retromod-1.4.0-snapshot.4-all.jar \
  --minecraft-jar client-26.3.jar --report-dir yeni-rapor
```

Araç Retromod'u geçici dizinde çalıştırır; dönüşmüş JAR'ı geçici dizinle birlikte siler, girdiyi hash ile kontrol eder ve yalnızca sonuç/rapor/log dosyalarını kaydeder. Çıktı dizini daha önce mevcut olmamalı. İsteğe bağlı bağımlılıklar dahil edilmediğinden doğrulama sorunlarının tümü gerçek çalışma zamanı hatası olmak zorunda değildir. Sıfır tespit bile oyun testi veya köprü doğrulaması değildir.

## Gerçek denemelerin özeti (15 Kasım 2026)

- **Resmî Twilight Forest 26.1.2 Fabric 4.9.823 → 26.3:** Retromod CLI çevrilmiş bir JAR üretti; doğrulama 291 bulgu bildirdi, 51'i diğer mod/kütüphanelere işaret ediyor. Çizim, dünya üretimi, sınıf/mixin farkları dahil uyarılar var. Oyunda denenmedi. Paketlenen `test-report-official-twilight/` klasöründe rapor ve günlük var, dönüştürülmüş mod yok.
- **Gayriresmî Twilight Forest 1.20.1 Fabric → 26.3:** CLI eksik bir uyumluluk sınıfı nedeniyle dönüşümü tamamlamadı. Kaynak dosya dağıtılmıyor; `derleme-kayitlari/twilight-1.20.1-deneme.log` ayrıntıları içerir.
- **Kilt 26.1.x:** kaynak, bağımlı alt modülleri ve JDK 25 ile denendi; temel derleme `validateAccessWidener` görevinde başarısız oldu. 26.1→26.3 değişkenleriyle deneysel `compileJava` denemesi de başarısız; çıktı 100 hata gösterdi. Bu sayı derleyici sınırı olabilir ve basit sürüm değiştirme denemesinden tek başına köprü tasarımının bütün durumu çıkarılamaz. Twill'in 26.3 proje tanımı kaynakta devre dışı. Ayrıntılar `derleme-kayitlari/` içindedir.

**Henüz Forge/NeoForge→Fabric köprüsü, oyun testi veya kurulabilir yeni mod yoktur.** Başka projelerin JAR'larını bu paketle yeniden dağıtmıyoruz.
