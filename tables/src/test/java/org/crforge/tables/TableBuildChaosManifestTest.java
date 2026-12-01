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
 * content set of {@link TableBuildTest} plus a manifest and its files, read with the synthetic
 * client schema {@code test-3}. None of the values is the game's.
 */
class TableBuildChaosManifestTest {

  private static final String SHA = "0123456789abcdef0123456789abcdef01234567";
  private static final DataVersion VERSION = new DataVersion("0.0.4", "test-3", SHA);
  private static final String MANIFEST = "csv_logic/chaos/chaos_manifest.toml";
  private static final ObjectMapper MAPPER = new ObjectMapper();

  @TempDir Path temp;

  /** The set's files: the manifest lists "second" before "first", and "second" twice. */
  static Map<String, String> files() {
    Map<String, String> files = TableBuildTest.files();
    files.put(
        MANIFEST,
        "[Second]\n Path='csv_logic/chaos/second.toml'\n"
            + "[First]\n Path='csv_logic/chaos/first.toml'\n"
            + "[SecondAgain]\n Path='csv_logic/chaos/second.toml'\n");
    files.put(
        "csv_logic/chaos/second.toml",
        "[BUFF.Rage]\nSpeedMultiplier = 1.35\nDamagePerSecond = 5\n\n"
            + "[EXT.Alpha_chaos]\nBase = \"CHARACTER.Alpha\"\nHitpoints = [\"+\", 1]\n\n"
            + "[NOT_A_TOKEN.Nothing]\nA = 1\n");
    files.put(
        "csv_logic/chaos/first.toml",
        "[CHARACTER.Delta]\nHitpoints = 10\n\n"
            + "[ACTION.ChaosSpawn]\nClassType = \"ActionSpawn\"\nCount = 3\n");
    return files;
  }

  private Path build(Map<String, String> files) throws IOException {
    Path cdn = temp.resolve("cdn");
    TableBuildTest.serve(cdn, files);
    return TableBuild.build(
        VERSION, AssetSource.folder(cdn), new AssetCache(temp.resolve("cache")));
  }

  private static JsonNode table(Path folder, String name) throws IOException {
    return MAPPER.readTree(folder.resolve(name + ".json").toFile());
  }

  @Test
  @DisplayName("the chaos files' rows follow the data manifest's, in the chaos manifest's order")
  void rowsAfterTheManifest() throws IOException {
    Path built = build(files());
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
  @DisplayName("a set without the chaos manifest its schema names is refused, naming it")
  void noManifest() {
    Map<String, String> files = files();
    files.remove(MANIFEST);
    assertThatThrownBy(() -> build(files))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining(MANIFEST);
  }

  @Test
  @DisplayName("a file the chaos manifest lists that the set has not is refused, naming it")
  void missingListedFile() {
    Map<String, String> files = files();
    files.remove("csv_logic/chaos/first.toml");
    assertThatThrownBy(() -> build(files))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("csv_logic/chaos/first.toml");
  }
}
