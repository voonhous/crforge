/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.tables;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Every row of a data set as the client's loaders stack it, before any rule is applied: a row is a
 * stack of layers, one per source that touches it, in the order the client loads them - the table's
 * CSV row, its registered TOML section, then every manifest section with its name, in manifest
 * order, then (client 17.456 on) the chaos manifest's files likewise, then every section of the
 * chaos-config step's data assets with its name, in the config's list order. A schema with {@code
 * manifest_order: path} pools both manifests' files instead ({@link
 * ClientSchema#manifestsByPath()}). Nothing is merged, inherited, patched or resolved here (that is
 * {@link TableResolver}).
 *
 * <p>A CSV layer holds every column of its file, each as the column's cells down the row's lines
 * (null where a line is shorter); a TOML layer holds the keys its section sets, as the client's
 * parser holds them: floats as float32, the string {@code scNull} as null.
 */
final class LoadModel {

  /**
   * The section type of an inheriting row: {@code [EXT.Name]} with {@code Base = "TOKEN.Other"}.
   */
  static final String EXT = "EXT";

  /** One source's layer of a row. */
  static final class Layer {
    /** The load order of the layer among all layers (a later repeat of a file sits between). */
    final double seq;

    /** csv, registered toml, patch, manifest, chaos, ext or embedded. */
    final String source;

    final String file;
    final String section;
    final Map<String, Object> values;

    /** Operator values resolved at link time, by column. */
    final Map<String, Object> resolved = new LinkedHashMap<>();

    Layer(double seq, String source, String file, String section, Map<String, Object> values) {
      this.seq = seq;
      this.source = source;
      this.file = file;
      this.section = section;
      this.values = values;
    }
  }

  /** A row of the model: its table key, name, the source that made it and its layers. */
  record ModelRow(String table, String name, String createdBy, List<Layer> layers) {}

  private final ClientSchema schema;
  private final GameFiles files;
  private final Map<String, Integer> tokens;
  private final Set<Integer> spellTables;
  private final Set<Integer> patchTables;

  /** The rows by table key and name, in creation order. */
  final Map<List<String>, ModelRow> rows = new LinkedHashMap<>();

  /** Each loaded CSV file's columns in order, as (name, declared type or null). */
  final Map<String, List<String[]>> csvColumns = new LinkedHashMap<>();

  /** The table key each loaded CSV file was registered to, in load order. */
  final Map<String, String> csvTables = new LinkedHashMap<>();

  /** data_manifest.toml as read. */
  final Map<String, Object> manifest;

  /** The chaos manifest the schema names, as read, or null when it names none. */
  final Map<String, Object> chaosManifest;

  private int layerCount;

  LoadModel(ClientSchema schema, GameFiles files) {
    this.schema = schema;
    this.files = files;
    this.tokens = schema.typeTokens();
    this.spellTables = schema.spellTables();
    this.patchTables = schema.patchTargets().keySet();
    this.manifest = ClientToml.read(files.text(GameFiles.MANIFEST));
    String chaos = schema.chaosManifest();
    this.chaosManifest = chaos == null ? null : ClientToml.read(files.text(chaos));
  }

  /**
   * Builds the model: the registered files in registration order, then the manifests' files (see
   * {@link ClientSchema#manifestsByPath()}), then the chaos-config step's data assets.
   */
  LoadModel build() {
    registered();
    if (schema.manifestsByPath()) {
      manifestPool();
    } else {
      manifestFiles(manifest, GameFiles.MANIFEST, "manifest");
      chaosManifestFiles();
    }
    chaosAssets();
    return this;
  }

  /** Every file either manifest lists, once, in byte order of its path. */
  private void manifestPool() {
    Map<String, String[]> pool = new TreeMap<>(LoadModel::byteOrder);
    for (String file : listedPaths(manifest, GameFiles.MANIFEST)) {
      pool.putIfAbsent(file, new String[] {GameFiles.MANIFEST, "manifest"});
    }
    if (chaosManifest != null) {
      for (String file : listedPaths(chaosManifest, schema.chaosManifest())) {
        pool.putIfAbsent(file, new String[] {schema.chaosManifest(), "chaos"});
      }
    }
    pool.forEach((file, from) -> manifestFile(file, from[0], from[1]));
  }

  private static int byteOrder(String a, String b) {
    return Arrays.compareUnsigned(
        a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
  }

  private void registered() {
    Set<List<String>> loaded = new HashSet<>();
    for (ClientSchema.Registration entry : schema.registrations()) {
      if (entry.kind().equals("manifest files")) {
        continue;
      }
      String key = entry.tableKey();
      for (String file : entry.files()) {
        // a file the client registers twice is loaded once
        if (!loaded.add(List.of(file, key))) {
          continue;
        }
        String text = files.text(file);
        if (text == null) {
          continue; // registered, not in the set
        }
        if (file.endsWith(".csv")) {
          csvFile(file, key, text);
        } else if (file.endsWith(".toml")) {
          tableToml(file, key, text);
        }
      }
    }
  }

  private void csvFile(String file, String key, String text) {
    List<List<String>> lines = ClientCsv.records(text);
    List<String> header = lines.size() > 0 ? lines.get(0) : List.of();
    List<String> types = lines.size() > 1 ? lines.get(1) : List.of();
    csvTables.put(file, key);
    List<String[]> columns = new ArrayList<>();
    for (int i = 0; i < header.size(); i++) {
      columns.add(new String[] {header.get(i), i < types.size() ? types.get(i) : null});
    }
    csvColumns.put(file, columns);
    // a row starts at a line whose first cell is set; the lines after it are its own
    List<String> names = new ArrayList<>();
    List<List<List<String>>> rowLines = new ArrayList<>();
    List<Integer> lineNumbers = new ArrayList<>();
    for (int n = 2; n < lines.size(); n++) {
      List<String> cells = lines.get(n);
      if (!cells.isEmpty() && !cells.get(0).isEmpty()) {
        names.add(cells.get(0));
        lineNumbers.add(n + 1);
        List<List<String>> own = new ArrayList<>();
        own.add(cells);
        rowLines.add(own);
      } else if (!rowLines.isEmpty()) {
        rowLines.get(rowLines.size() - 1).add(cells);
      }
    }
    for (int r = 0; r < names.size(); r++) {
      List<List<String>> own = rowLines.get(r);
      int width = header.size();
      for (List<String> c : own) {
        width = Math.max(width, c.size());
      }
      Map<String, Object> values = new LinkedHashMap<>();
      for (int i = 0; i < width; i++) {
        List<String> cells = new ArrayList<>();
        for (List<String> c : own) {
          cells.add(i < c.size() ? c.get(i) : null);
        }
        values.put(i < header.size() ? header.get(i) : "#" + i, cells);
      }
      layer(key, names.get(r), file, "line " + lineNumbers.get(r), "csv", values);
    }
  }

  @SuppressWarnings("unchecked")
  private void tableToml(String file, String key, String text) {
    Map<String, Object> doc = clientValues(ClientToml.read(text));
    Integer table = isDigits(key) ? Integer.valueOf(key) : null;
    for (Map.Entry<String, Object> e : doc.entrySet()) {
      String name = e.getKey();
      Map<String, Object> body = (Map<String, Object>) e.getValue();
      if (tokens.containsKey(name) || name.equals(EXT)) {
        typed(file, name, body, "registered toml");
      } else if (table != null && patchTables.contains(table)) {
        layer(key, name, file, name, "patch", body);
      } else {
        layer(key, name, file, name, "registered toml", body);
      }
    }
  }

  /**
   * The chaos manifest's files, when the schema names one: listed as the data manifest lists its
   * files, loaded after the chaos-config step as that step's data assets were before client 17.456.
   */
  private void chaosManifestFiles() {
    if (chaosManifest != null) {
      manifestFiles(chaosManifest, schema.chaosManifest(), "chaos");
    }
  }

  /**
   * The paths a manifest lists, in its order, repeats kept.
   *
   * @throws IllegalStateException naming the manifest, for an entry that is not a table with a
   *     string {@code Path}
   */
  static List<String> listedPaths(Map<String, Object> listing, String manifestPath) {
    List<String> paths = new ArrayList<>();
    for (Map.Entry<String, Object> entry : listing.entrySet()) {
      if (!(entry.getValue() instanceof Map<?, ?> m) || !(m.get("Path") instanceof String path)) {
        throw new IllegalStateException(
            manifestPath + ": the entry " + entry.getKey() + " is not a table with a Path");
      }
      paths.add(path);
    }
    return paths;
  }

  private void manifestFiles(Map<String, Object> listing, String manifestPath, String source) {
    for (String file : new LinkedHashSet<>(listedPaths(listing, manifestPath))) {
      manifestFile(file, manifestPath, source);
    }
  }

  @SuppressWarnings("unchecked")
  private void manifestFile(String file, String manifestPath, String source) {
    String text = files.text(file);
    if (text == null) {
      throw new IllegalStateException(manifestPath + " lists " + file + ", which the set has not");
    }
    Map<String, Object> doc = clientValues(ClientToml.read(text));
    for (Map.Entry<String, Object> e : doc.entrySet()) {
      String token = e.getKey();
      if (tokens.containsKey(token) || token.equals(EXT)) {
        typed(file, token, (Map<String, Object>) e.getValue(), source);
      }
      // any other token: the client faults on the section, which makes no row
    }
  }

  /**
   * The chaos-config step: each data asset's data member is loaded as a manifest file is, its
   * sections keyed by type token, after every manifest file and before the pending EXT rows are
   * linked at the end of the load. An asset without that member, or whose member is not an object,
   * adds nothing.
   */
  @SuppressWarnings("unchecked")
  private void chaosAssets() {
    ClientSchema.AssetDatabase database = schema.assetDatabase();
    for (AssetDatabase.DataAsset asset : files.chaosAssets()) {
      Map<String, Object> doc;
      try {
        doc = ClientJson.read(asset.text());
      } catch (IllegalArgumentException e) {
        throw new IllegalArgumentException(asset.path() + ": " + e.getMessage(), e);
      }
      if (!(doc.get(database.dataMember()) instanceof Map<?, ?> data)) {
        continue;
      }
      for (Map.Entry<String, Object> e : ((Map<String, Object>) data).entrySet()) {
        String token = e.getKey();
        if (!tokens.containsKey(token) && !token.equals(EXT)) {
          continue; // as a manifest file's section of any other token: no row
        }
        if (!(e.getValue() instanceof Map<?, ?> sections)) {
          throw new IllegalArgumentException(
              asset.path() + ": the " + token + " sections are not an object");
        }
        for (Map.Entry<?, ?> section : sections.entrySet()) {
          if (!(section.getValue() instanceof Map<?, ?>)) {
            throw new IllegalArgumentException(
                asset.path()
                    + ": the section "
                    + token
                    + "."
                    + section.getKey()
                    + " is not an object");
          }
        }
        typed(asset.path(), token, (Map<String, Object>) sections, "chaos");
      }
    }
  }

  @SuppressWarnings("unchecked")
  private void typed(String file, String token, Map<String, Object> sections, String source) {
    for (Map.Entry<String, Object> e : sections.entrySet()) {
      String name = e.getKey();
      Map<String, Object> body = (Map<String, Object>) e.getValue();
      String section = token + "." + name;
      if (token.equals(EXT)) {
        Object base = body.get("Base");
        String tok = null;
        if (base instanceof String s && s.contains(".")) {
          tok = s.substring(0, s.indexOf('.'));
        }
        if (tok == null || !tokens.containsKey(tok)) {
          continue; // a Base naming no type token: dropped without a message
        }
        layer(String.valueOf(tokens.get(tok)), name, file, section, "ext", body);
        continue;
      }
      int table = tokens.get(token);
      if (spellTables.contains(table) && !rows.containsKey(List.of(String.valueOf(table), name))) {
        continue; // a spell section needs its row in the spells CSV
      }
      layer(String.valueOf(table), name, file, section, source, body);
    }
  }

  private void layer(
      String table,
      String name,
      String file,
      String section,
      String source,
      Map<String, Object> v) {
    ModelRow row =
        rows.computeIfAbsent(
            List.of(table, name), k -> new ModelRow(table, name, source, new ArrayList<>()));
    row.layers().add(new Layer(++layerCount, source, file, section, v));
  }

  /** A TOML value as the client's parser holds it: floats as float32, scNull as null. */
  @SuppressWarnings("unchecked")
  static <T> T clientValues(T value) {
    if (value instanceof Map<?, ?> map) {
      Map<String, Object> out = new LinkedHashMap<>();
      for (Map.Entry<?, ?> e : map.entrySet()) {
        out.put((String) e.getKey(), clientValues(e.getValue()));
      }
      return (T) out;
    }
    if (value instanceof List<?> list) {
      List<Object> out = new ArrayList<>();
      for (Object x : list) {
        out.add(clientValues(x));
      }
      return (T) out;
    }
    if (value instanceof Double d) {
      return (T) Double.valueOf((float) d.doubleValue());
    }
    if ("scNull".equals(value)) {
      return null;
    }
    return value;
  }

  /** Python's str.isdigit for the table keys: one or more decimal digits. */
  static boolean isDigits(String s) {
    if (s.isEmpty()) {
      return false;
    }
    for (int i = 0; i < s.length(); i++) {
      if (!Character.isDigit(s.charAt(i))) {
        return false;
      }
    }
    return true;
  }
}
