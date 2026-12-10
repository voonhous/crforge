/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.fidelity;

import static org.crforge.core.util.ValidationUtils.checkState;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.crforge.core.battle.data.GameVersions;

/**
 * Collects {@link Fidelity} declarations from the compiled classes and renders them as a report.
 *
 * <p>Run it with {@code ./gradlew :core:fidelityReport}, or with {@code --all} to list every class
 * rather than only the ones carrying a note.
 *
 * <p>Every class is in scope and starts at {@link FidelityStatus#GUESS}, so the ledger cannot miss
 * anything by being told about the wrong set of classes. The number worth watching early is how
 * many classes are established, not what fraction: the denominator still counts plumbing that will
 * never need tracing, so a percentage would be misleading until that is separated out.
 *
 * <p>Classes are discovered by walking the compiled output rather than a hand-maintained list, so a
 * new class cannot be left out by forgetting to register it.
 */
public final class FidelityLedger {

  /** The package the ledger reports on. */
  public static final String REPORTED_PACKAGE = "org.crforge.core";

  /** The ledger's own package, excluded because the tool does not report on itself. */
  private static final String OWN_PACKAGE = "org.crforge.core.fidelity";

  private FidelityLedger() {
    // Utility class
  }

  /** One class's declared fidelity, with the game client the claim was last checked on. */
  public record Entry(String className, FidelityStatus status, String note, String client) {

    /** Simple name, for a report that is readable without the package noise. */
    public String simpleName() {
      return className.substring(className.lastIndexOf('.') + 1);
    }

    /** Whether this entry says anything beyond the default, and so is worth listing. */
    public boolean isNoteworthy() {
      return status != FidelityStatus.GUESS || !note.isBlank();
    }
  }

  /**
   * Scans {@link #REPORTED_PACKAGE} and returns one entry per class, sorted by status then name.
   * Unannotated classes come back as {@link FidelityStatus#GUESS} rather than being omitted, so the
   * report counts the whole codebase instead of only the annotated part.
   */
  public static List<Entry> scan() {
    List<Entry> entries = new ArrayList<>();
    for (String className : reportedClassNames()) {
      Fidelity declared = load(className).getDeclaredAnnotation(Fidelity.class);
      entries.add(
          declared == null
              ? new Entry(className, FidelityStatus.GUESS, "", "")
              : new Entry(className, declared.status(), declared.note(), declared.client()));
    }
    entries.sort(Comparator.comparing(Entry::status).thenComparing(Entry::className));
    return entries;
  }

  /**
   * Entries claiming {@link FidelityStatus#TRACED} or {@link FidelityStatus#PARTIAL} without a
   * note, or without a client the battle has followed ({@link GameVersions#REFERENCE_CLIENTS}).
   * Those are the two statuses someone could build on, so an unexplained or unplaced one is treated
   * as a build failure; a bare {@link FidelityStatus#GUESS} needs no justification.
   */
  public static List<Entry> unjustified(List<Entry> entries) {
    return entries.stream()
        .filter(FidelityLedger::isClaim)
        .filter(
            entry ->
                entry.note().isBlank() || !GameVersions.REFERENCE_CLIENTS.contains(entry.client()))
        .toList();
  }

  /**
   * Claims last checked on an older client than the one the battle follows now ({@link
   * GameVersions#REFERENCE_CLIENT}). They may still hold, and the reference battles recorded on the
   * new client hold the parts they reach, but nobody has checked the rest on it. Not a failure: a
   * client move would otherwise fail every claim at once.
   */
  public static List<Entry> notOnReferenceClient(List<Entry> entries) {
    return entries.stream()
        .filter(FidelityLedger::isClaim)
        .filter(entry -> !entry.client().equals(GameVersions.REFERENCE_CLIENT))
        .toList();
  }

  /** Whether an entry claims something is established, in whole or in part. */
  private static boolean isClaim(Entry entry) {
    return entry.status() == FidelityStatus.TRACED || entry.status() == FidelityStatus.PARTIAL;
  }

  /**
   * Renders the counts followed by the classes worth listing. A bare {@link FidelityStatus#GUESS}
   * says nothing the default did not already say, so those are a count only unless {@code listAll}
   * is set; otherwise they would bury the entries someone has actually recorded something about.
   */
  public static String render(List<Entry> entries, boolean listAll) {
    Map<FidelityStatus, List<Entry>> byStatus = new EnumMap<>(FidelityStatus.class);
    for (Entry entry : entries) {
      byStatus.computeIfAbsent(entry.status(), status -> new ArrayList<>()).add(entry);
    }

    StringBuilder report = new StringBuilder("Fidelity ledger -- " + REPORTED_PACKAGE + "\n\n");
    for (FidelityStatus status : FidelityStatus.values()) {
      report.append(
          String.format("  %-11s %3d%n", status, byStatus.getOrDefault(status, List.of()).size()));
    }
    report.append(String.format("  %-11s %3d%n", "total", entries.size()));

    // How many claims each client was last checked on, newest first, the reference client marked
    report.append("\nTRACED and PARTIAL by the client last checked on\n");
    List<String> clients = new ArrayList<>(GameVersions.REFERENCE_CLIENTS);
    Collections.reverse(clients);
    for (String client : clients) {
      long count =
          entries.stream()
              .filter(FidelityLedger::isClaim)
              .filter(entry -> entry.client().equals(client))
              .count();
      String label =
          client.equals(GameVersions.REFERENCE_CLIENT) ? client + " (reference)" : client;
      report.append(String.format("  %-25s %3d%n", label, count));
    }

    for (FidelityStatus status : FidelityStatus.values()) {
      List<Entry> inStatus = byStatus.getOrDefault(status, List.of());
      List<Entry> listed =
          listAll ? inStatus : inStatus.stream().filter(Entry::isNoteworthy).toList();
      if (listed.isEmpty()) {
        continue;
      }
      report.append("\n").append(status).append("\n");
      for (Entry entry : listed) {
        report.append("  ").append(entry.simpleName());
        if (!entry.client().isEmpty()) {
          report.append(" [").append(entry.client()).append("]");
        }
        if (!entry.note().isEmpty()) {
          report.append(" -- ").append(entry.note());
        }
        report.append("\n");
      }
    }
    return report.toString();
  }

  /** Prints the report. Entry point for the {@code fidelityReport} Gradle task. */
  public static void main(String[] args) {
    System.out.print(render(scan(), List.of(args).contains("--all")));
  }

  /** Binary names of every reported class in the compiled output, excluding nested classes. */
  private static List<String> reportedClassNames() {
    Path root = compiledClassesRoot();
    try (Stream<Path> files = Files.walk(root)) {
      return files
          .filter(path -> path.toString().endsWith(".class"))
          .map(path -> toBinaryName(root, path))
          .filter(name -> name.startsWith(REPORTED_PACKAGE + "."))
          .filter(name -> !name.startsWith(OWN_PACKAGE + "."))
          // Nested and anonymous classes are covered by their enclosing class's declaration
          .filter(name -> name.indexOf('$') < 0)
          .sorted()
          .toList();
    } catch (IOException e) {
      throw new UncheckedIOException("Failed to walk compiled classes under " + root, e);
    }
  }

  /**
   * Loads a class without initializing it. The ledger only reads annotations, and running static
   * initializers for every class just to report on them would be a needless side effect.
   */
  private static Class<?> load(String className) {
    try {
      return Class.forName(className, false, FidelityLedger.class.getClassLoader());
    } catch (ClassNotFoundException e) {
      throw new IllegalStateException("Compiled class could not be loaded: " + className, e);
    }
  }

  private static String toBinaryName(Path root, Path classFile) {
    String relative = root.relativize(classFile).toString();
    return relative.substring(0, relative.length() - ".class".length()).replace('/', '.');
  }

  /**
   * Directory holding this class's compiled output. The ledger is only ever run from a build or a
   * test, where the code source is an exploded directory; a packaged jar would need walking
   * differently, so fail loudly rather than silently reporting nothing.
   */
  private static Path compiledClassesRoot() {
    try {
      Path location =
          Path.of(FidelityLedger.class.getProtectionDomain().getCodeSource().getLocation().toURI());
      checkState(
          Files.isDirectory(location),
          () -> "Fidelity ledger needs exploded classes, got: " + location);
      return location;
    } catch (URISyntaxException e) {
      throw new IllegalStateException("Could not locate compiled classes", e);
    }
  }
}
