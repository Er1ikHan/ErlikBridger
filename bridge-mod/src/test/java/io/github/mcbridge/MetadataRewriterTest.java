package io.github.mcbridge;

import io.github.mcbridge.metadata.MiniJson;
import io.github.mcbridge.metadata.ModMetadataRewriter;
import io.github.mcbridge.metadata.ModMetadataRewriter.ForgeModEntry;
import io.github.mcbridge.metadata.ModMetadataRewriter.LoaderFlavor;
import io.github.mcbridge.metadata.ModMetadataRewriter.RewriteResult;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.*;

class MetadataRewriterTest {

    @Test
    void rewritesLegacyFabricMetadataAndMigratesLegacyFabricId() {
        String raw = """
                {
                  "schemaVersion": 1,
                  "id": "legacy_example",
                  "version": "1.0.0",
                  "depends": {
                    "fabricloader": ">=0.14.21",
                    "fabric": ">=0.92.0",
                    "minecraft": "~1.20.1",
                    "other_lib": ">=1.0.0 <2.0.0",
                  },
                  "breaks": {
                    "minecraft": "<1.20"
                  }
                }
                """;

        RewriteResult res = ModMetadataRewriter.inspectAndRewriteFabric(raw, "deadbeef");
        assertTrue(res.needsTransform());
        assertEquals(LoaderFlavor.FABRIC, res.flavor());
        assertEquals("legacy_example", res.modId());

        Map<String, Object> parsed = MiniJson.parseObject(res.fabricModJson());
        Map<String, Object> depends = MiniJson.asObject(parsed.get("depends"));
        assertEquals(">=26.0", depends.get("minecraft"));
        assertFalse(depends.containsKey("fabric"));
        assertEquals("*", depends.get("fabric-api"));
        assertEquals("*", depends.get("other_lib"));
        assertNull(parsed.get("breaks"));

        Map<String, Object> custom = MiniJson.asObject(parsed.get("custom"));
        Map<String, Object> bridge = MiniJson.asObject(custom.get("mc_bridge"));
        assertEquals(Boolean.TRUE, bridge.get("bridged"));
        assertEquals("26.3", bridge.get("targetMinecraft"));
        assertEquals("deadbeef", bridge.get("sourceSha256"));
    }

    @Test
    void native263FabricModDoesNotRequireRewrite() {
        String raw = """
                {
                  "schemaVersion": 1,
                  "id": "native_mod",
                  "version": "2.1.0+26.3",
                  "depends": {
                    "fabricloader": ">=0.20.0",
                    "minecraft": "~26.3"
                  }
                }
                """;
        RewriteResult res = ModMetadataRewriter.inspectAndRewriteFabric(raw, "cafebabe");
        assertFalse(res.needsTransform());
    }

    @Test
    void synthesizesFabricMetadataFromNeoforgeTomlManifestAndModAnnotation() throws Exception {
        String toml = """
                modLoader="javafml"
                loaderVersion="[4,)"
                license="MIT"

                [[mods]]
                modId="MyNeoMod"
                version="${file.jarVersion}"
                displayName="My Neo Mod"
                authors="Alice, Bob"
                description='''Multi-line
                mod description'''

                [[mixins]]
                config="myneomod.mixins.json"

                [[dependencies.MyNeoMod]]
                modId="neoforge"
                type="required"
                versionRange="[21.1,)"

                [[dependencies.MyNeoMod]]
                modId="minecraft"
                type="required"
                versionRange="[26.2]"

                [[dependencies.MyNeoMod]]
                modId="nicktaleapi"
                type="required"
                versionRange="[1.0,)"

                [[dependencies.MyNeoMod]]
                modId="jei"
                type="optional"
                """;

        String manifestText = "Manifest-Version: 1.0\r\nImplementation-Version: 0.1.5-neoforge\r\nMixinConfigs: extra.mixins.json\r\n\r\n";
        Manifest manifest = new Manifest(new ByteArrayInputStream(manifestText.getBytes(StandardCharsets.UTF_8)));

        RewriteResult res = ModMetadataRewriter.synthesizeFromToml(
                LoaderFlavor.NEOFORGE,
                toml,
                manifest,
                List.of(new ForgeModEntry("MyNeoMod", "com.example.MyNeoModMain")),
                "01234567"
        );

        assertTrue(res.needsTransform());
        assertEquals(LoaderFlavor.NEOFORGE, res.flavor());
        assertEquals("myneomod", res.modId());
        assertEquals("0.1.5-neoforge", res.version());
        assertEquals("[26.2]", res.detectedMcVersion());

        Map<String, Object> fmj = MiniJson.parseObject(res.fabricModJson());
        Map<String, Object> depends = MiniJson.asObject(fmj.get("depends"));
        assertTrue(depends.containsKey("mc_bridge"));
        assertTrue(depends.containsKey("nicktaleapi"));
        assertFalse(depends.containsKey("neoforge"));
        assertFalse(depends.containsKey("jei"));

        Map<String, Object> suggests = MiniJson.asObject(fmj.get("suggests"));
        assertEquals("*", suggests.get("jei"));

        List<Object> mixins = MiniJson.asArray(fmj.get("mixins"));
        assertEquals(List.of("myneomod.mixins.json", "extra.mixins.json"), mixins);

        Map<String, Object> entrypoints = MiniJson.asObject(fmj.get("entrypoints"));
        List<Object> mainEps = MiniJson.asArray(entrypoints.get("main"));
        Map<String, Object> firstEp = MiniJson.asObject(mainEps.getFirst());
        assertEquals("mcbridge", firstEp.get("adapter"));
        assertEquals("forge-init:com.example.MyNeoModMain", firstEp.get("value"));
    }

    @Test
    void relaxes1165FabricMetadataIncludingJavaUpperBoundsAndVersionArrays() {
        String raw = """
                {
                  "schemaVersion": 1,
                  "id": "ancient_1165",
                  "version": "1.2.0",
                  "depends": {
                    "fabricloader": ">=0.11.0",
                    "fabric": "*",
                    "minecraft": ["1.16.5", "1.17.1"],
                    "java": "17"
                  },
                  "breaks": {
                    "java": ">17",
                    "minecraft": ">=1.18"
                  }
                }
                """;
        RewriteResult res = ModMetadataRewriter.inspectAndRewriteFabric(raw, "1165hash");
        assertTrue(res.needsTransform());
        Map<String, Object> parsed = MiniJson.parseObject(res.fabricModJson());
        Map<String, Object> depends = MiniJson.asObject(parsed.get("depends"));
        assertEquals(">=26.0", depends.get("minecraft"));
        assertEquals(">=8", depends.get("java"));
        assertEquals(">=0.16.0", depends.get("fabricloader"));
        assertEquals("*", depends.get("fabric-api"));
        assertNull(parsed.get("breaks"));
    }

    @Test
    void synthesizes1165ForgeModsTomlWithCaseInsensitiveDependencies() {
        String toml = """
                modLoader="javafml"
                loaderVersion="[36,)"
                license="MIT"

                [[mods]]
                modId="OldForge"
                version="1.16.5-2.0"
                displayName="Old Forge 1.16.5 Mod"
                description='''First line
                second line'''

                [[dependencies.oldforge]]
                modId="forge"
                mandatory=true
                versionRange="[36.2.0,)"

                [[dependencies.oldforge]]
                modId="minecraft"
                mandatory=true
                versionRange="[1.16.5,1.17)"

                [[dependencies.oldforge]]
                modId="curios"
                mandatory=true
                versionRange="[1.16.5-4.0,)"
                """;
        RewriteResult res = ModMetadataRewriter.synthesizeFromToml(
                LoaderFlavor.FORGE,
                toml,
                null,
                List.of(new ForgeModEntry("oldforge", "com.example.OldForgeMain")),
                "forge1165"
        );
        assertEquals(LoaderFlavor.FORGE, res.flavor());
        assertEquals("oldforge", res.modId());
        assertEquals("[1.16.5,1.17)", res.detectedMcVersion());
        Map<String, Object> fmj = MiniJson.parseObject(res.fabricModJson());
        Map<String, Object> depends = MiniJson.asObject(fmj.get("depends"));
        assertEquals(">=26.0", depends.get("minecraft"));
        assertEquals("*", depends.get("curios"));
        assertFalse(depends.containsKey("forge"));
        assertTrue(fmj.containsKey("entrypoints"));
    }
}
