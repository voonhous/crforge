/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.tables;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Building tables end to end with a chaos manifest, as client 17.456 ships its chaos content: the
 * content set of {@link TableBuildTest} plus a manifest and its files. Schema {@code test-3} names
 * the manifest where 17.456 has it; {@code test-4} puts it at the set's root. None of the values is
 * the game's.
 */
class TableBuildChaosManifestTest {

  private static final String SHA = "0123456789abcdef0123456789abcdef01234567";
  private static final DataVersion CHAOS = new DataVersion("0.0.4", "test-3", SHA);
  private static final DataVersion AT_ROOT = new DataVersion("0.0.5", "test-4", SHA);
  private static final String MANIFEST = "csv_logic/chaos/chaos_manifest.toml";
  private static final String DATA_MANIFEST = "data_manifest.toml";
  private static final ObjectMapper MAPPER = new ObjectMapper();

  @TempDir Path temp;
  private int builds;

  /** The set's files: the chaos manifest lists "second" before "first". */
  static Map<String, String> files() {
    Map<String, String> files = TableBuildTest.files();
    files.put(
        MANIFEST,
        "[Second]\n Path='csv_logic/chaos/second.toml'\n"
            + "[First]\n Path='csv_logic/chaos/first.toml'\n");
    files.put(
        "csv_logic/chaos/second.toml",
        "[BUFF.Rage]\nSpeedMultiplier = 1.35\nDamagePerSecond = 5\n\n"
            + "[EXT.Alpha_chaos]\nBase = \"CHARACTER.Alpha\"\nHitpoints = [\"+\", 1]\n\n"
            + "[NOT_A_TOKEN.Nothing]\nA = 1\n");
    files.put(
        "csv_logic/chaos/first.toml",
        "[CHARACTER.Delta]\nHitpoints = 10\n\n"
            + "[ACTION.ChaosSpawn]\nClassType = \"ActionSpawn\"\nCount = 3\n");
    // set by no listing unless a test lists them
    files.put("csv_logic/characters/fast.toml", "[CHARACTER.Alpha]\nSpeed = 3.0\n");
    files.put("csv_logic/chaos/tough.toml", "[CHARACTER.Delta]\nHitpoints = 20\n");
    return files;
  }

  private Path build(DataVersion version, Map<String, String> files) throws IOException {
    Path cdn = temp.resolve("cdn" + builds);
    Path cache = temp.resolve("cache" + builds++);
    TableBuildTest.serve(cdn, files);
    return TableBuild.build(version, AssetSource.folder(cdn), new AssetCache(cache));
  }

  private static JsonNode table(Path folder, String name) throws IOException {
    return MAPPER.readTree(folder.resolve(name + ".json").toFile());
  }

  private static String listing(String... paths) {
    StringBuilder out = new StringBuilder();
    for (int i = 0; i < paths.length; i++) {
      out.append("[Entry").append(i).append("]\n Path='").append(paths[i]).append("'\n");
    }
    return out.toString();
  }

  @Test
  @DisplayName("the chaos files' rows follow the data manifest's, in the chaos manifest's order")
  void rowsAfterTheManifest() throws IOException {
    Path built = build(CHAOS, files());
    JsonNode buffs = table(built, "character_buffs").path("rows");
    assertThat(buffs.path("Rage").path("index").asInt()).isEqualTo(1);
    assertThat(buffs.path("Rage").path("columns").path("DamagePerSecond").asInt()).isEqualTo(5);

    JsonNode characters = table(built, "characters").path("rows");
    assertThat(characters.path("Gamma").path("index").asInt()).isEqualTo(2);
    assertThat(characters.path("Alpha_chaos").path("index").asInt()).isEqualTo(3);
    assertThat(characters.path("Delta").path("index").asInt()).isEqualTo(4);
    assertThat(characters.path("Alpha_EV1").path("index").asInt()).isEqualTo(5);
    assertThat(characters.path("Alpha_chaos").path("columns").path("Hitpoints").asInt())
        .isEqualTo(701);
    assertThat(table(built, "actions").path("actions").path("ChaosSpawn").path("class").asText())
        .isEqualTo("LogicActionSpawnData");
  }

  @Test
  @DisplayName("a file the data manifest lists again loads again there, over the files between")
  void dataManifestRepeatLoadsAgain() throws IOException {
    Map<String, String> files = files();
    files.put(
        DATA_MANIFEST,
        listing(
            "csv_logic/characters/gamma.toml",
            "csv_logic/characters/fast.toml",
            "csv_logic/characters/gamma.toml"));
    JsonNode characters = table(build(CHAOS, files), "characters").path("rows");
    assertThat(characters.path("Alpha").path("columns").path("Speed").asDouble()).isEqualTo(2.0);
    assertThat(characters.path("Gamma").path("index").asInt()).isEqualTo(2);
    assertThat(characters.path("Gamma").path("columns").path("Hitpoints").asInt()).isEqualTo(750);
  }

  @Test
  @DisplayName("a file the chaos manifest lists again loads again there, over the files between")
  void chaosManifestRepeatLoadsAgain() throws IOException {
    Map<String, String> files = files();
    files.put(
        MANIFEST,
        listing(
            "csv_logic/chaos/first.toml",
            "csv_logic/chaos/tough.toml",
            "csv_logic/chaos/first.toml"));
    JsonNode characters = table(build(CHAOS, files), "characters").path("rows");
    assertThat(characters.path("Delta").path("columns").path("Hitpoints").asInt()).isEqualTo(10);
    assertThat(characters.path("Delta").path("index").asInt()).isEqualTo(3);
  }

  @Test
  @DisplayName("a file both manifests list loads again at the chaos manifest's listing")
  void repeatAcrossTheManifestsLoadsAgain() throws IOException {
    Map<String, String> files = files();
    files.put(
        MANIFEST, listing("csv_logic/characters/fast.toml", "csv_logic/characters/gamma.toml"));
    JsonNode characters = table(build(CHAOS, files), "characters").path("rows");
    assertThat(characters.path("Alpha").path("columns").path("Speed").asDouble()).isEqualTo(2.0);
    assertThat(characters.path("Gamma").path("index").asInt()).isEqualTo(2);
  }

  @Test
  @DisplayName("the chaos manifest's files follow the data manifest's, wherever it lies")
  void listedAtTheRoot() throws IOException {
    Map<String, String> files = files();
    files.remove(MANIFEST);
    files.put("chaos_manifest.toml", "[First]\n Path='csv_logic/chaos/first.toml'\n");
    Path built = build(AT_ROOT, files);
    JsonNode characters = table(built, "characters").path("rows");
    assertThat(characters.path("Gamma").path("index").asInt()).isEqualTo(2);
    assertThat(characters.path("Delta").path("index").asInt()).isEqualTo(3);
  }

  @Test
  @DisplayName("a set without the chaos manifest its schema names is refused, naming it")
  void noManifest() {
    Map<String, String> files = files();
    files.remove(MANIFEST);
    assertThatThrownBy(() -> build(CHAOS, files))
        .isInstanceOf(IOException.class)
        .hasMessageContaining("lists no " + MANIFEST);
  }

  @Test
  @DisplayName("a manifest entry that is not a table with a Path is refused, naming both")
  void entryWithoutPath() {
    Map<String, String> files = files();
    files.put(MANIFEST, "Version = 2\n" + files.get(MANIFEST));
    assertThatThrownBy(() -> build(CHAOS, files))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining(MANIFEST)
        .hasMessageContaining("Version");
  }

  @Test
  @DisplayName("a file the chaos manifest lists that the set has not is refused, naming both")
  void missingListedFile() {
    Map<String, String> files = files();
    files.remove("csv_logic/chaos/first.toml");
    assertThatThrownBy(() -> build(CHAOS, files))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining(MANIFEST + " lists csv_logic/chaos/first.toml");
  }
}
