/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.conformance;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * The smoke observation schemas a run can be made in. A run names its schema and observation scope
 * in its identity; any other pair is refused, so a reference of an unknown contract is never
 * answered with a trace of another.
 */
public enum SmokeSchema {

  /**
   * The exact-horizon contract: tick 0 and then exactly {@code ticks} steps. A battle that stops
   * stepping before the horizon cannot be represented and makes the run invalid.
   */
  V1(
      "crforge.native-battle-smoke.v1",
      "tick/rng/live-entity-position/character-hp-state/hand-elixir",
      false),

  /**
   * The terminal-aware contract: every observation also carries the battle's own stop predicate
   * ({@code stopped}), and the run steps until the last observation is stopped or the requested
   * horizon is reached, whichever is first. The manifest records the steps actually executed and
   * why the run ended.
   */
  V2(
      "crforge.native-battle-smoke.v2",
      "tick/rng/live-entity-position/character-hp-state/hand-elixir/stopped",
      true),

  /**
   * The exact-horizon contract of {@link #V1} with every entity's card play identity: each entity
   * also carries its deck slot, cast id, variant and card id ({@code deck_slot}, {@code cast_id},
   * {@code variant}, {@code card_id}).
   */
  V3(
      "crforge.native-battle-smoke.v3",
      "tick/rng/live-entity-position/character-hp-state/hand-elixir/entity-identity",
      false),

  /**
   * The terminal-aware contract of {@link #V2} with every entity's card play identity, as {@link
   * #V3} adds it. A reference of the schema names no scope: one that records its executed steps and
   * termination is of this contract, one that records neither of {@link #V3}'s.
   */
  V3_TERMINAL(
      "crforge.native-battle-smoke.v3",
      "tick/rng/live-entity-position/character-hp-state/hand-elixir/stopped/entity-identity",
      true),

  /**
   * The exact-horizon contract of {@link #V3}, whose reference also carries the game's own per-play
   * statistics of each side as they stand after the last observation ({@code card_stats.json}
   * beside the trace). The observations are those of {@link #V3}; the statistics are not compared
   * here (the stats module holds its sums to them).
   */
  V4(
      "crforge.native-battle-smoke.v4",
      "tick/rng/live-entity-position/character-hp-state/hand-elixir/entity-identity/card-stats",
      false),

  /**
   * The terminal-aware contract of {@link #V3_TERMINAL}, whose reference also carries the game's
   * own per-play statistics, as {@link #V4} has them. Its reference is told from one of {@link #V4}
   * as a reference of {@link #V3_TERMINAL} is from one of {@link #V3}.
   */
  V4_TERMINAL(
      "crforge.native-battle-smoke.v4",
      "tick/rng/live-entity-position/character-hp-state/hand-elixir/stopped/entity-identity"
          + "/card-stats",
      true);

  /** The scope's part in a schema that observes every entity's card play identity. */
  private static final String IDENTITY_SCOPE = "/entity-identity";

  private final String id;
  private final String observationScope;
  private final boolean terminal;

  SmokeSchema(String id, String observationScope, boolean terminal) {
    this.id = id;
    this.observationScope = observationScope;
    this.terminal = terminal;
  }

  /** Whether every entity's observation carries its card play identity. */
  public boolean identity() {
    return observationScope.contains(IDENTITY_SCOPE);
  }

  /**
   * The schema of a reference or a run, from its fields: its {@code schema}, and for a schema of
   * two contracts whether it records its executed steps ({@code executed_ticks}), which only a
   * terminal-aware run does.
   *
   * @param manifest the reference's or the run's fields
   * @return the schema, or empty for one not supported
   */
  public static Optional<SmokeSchema> ofManifest(JsonNode manifest) {
    String schemaId = manifest.path("schema").asText();
    boolean executed = manifest.has("executed_ticks");
    List<SmokeSchema> named = Arrays.stream(values()).filter(s -> s.id.equals(schemaId)).toList();
    if (named.size() <= 1) {
      return named.stream().findFirst();
    }
    return named.stream().filter(s -> s.terminal == executed).findFirst();
  }

  /** The schema's name, as a manifest's {@code schema} field gives it. */
  public String id() {
    return id;
  }

  /** The observation scope that goes with the schema, as a manifest's field gives it. */
  public String observationScope() {
    return observationScope;
  }

  /** Whether the run stops at the battle's own stop state and observes the stop predicate. */
  public boolean terminal() {
    return terminal;
  }

  /**
   * The schema an identity names.
   *
   * @param id the identity's {@code schema}
   * @param observationScope the identity's {@code observation_scope}
   * @throws IllegalArgumentException when the pair is not a supported schema and its scope
   */
  public static SmokeSchema of(String id, String observationScope) {
    return Arrays.stream(values())
        .filter(s -> s.id.equals(id) && s.observationScope.equals(observationScope))
        .findFirst()
        .orElseThrow(
            () ->
                new IllegalArgumentException(
                    "not a supported smoke schema and observation scope: "
                        + id
                        + " / "
                        + observationScope));
  }
}
