/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.conformance;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.replay.ReplayBattle;
import org.crforge.core.battle.replay.ReplayScenario;
import org.crforge.core.battle.replay.ScenarioPlan;
import org.crforge.core.battle.replay.ScenarioShape;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.openjdk.jmh.annotations.AuxCounters;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Threads;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.infra.BenchmarkParams;
import org.openjdk.jmh.infra.Blackhole;
import org.openjdk.jmh.infra.ThreadParams;

/**
 * Measures how many battle steps a second the battle core runs, headless, on the scenarios of a
 * references folder.
 *
 * <p>Each case's scenario is translated once ({@link ReplayScenario}) and run once before anything
 * is measured: a case the battle core refuses, at translation or in a step, is left out. One
 * operation is one whole pass over the workload's list: it builds the battle of every case once
 * ({@link ReplayBattle#build}) and steps it until it stops or reaches the case's horizon, as a
 * reference run steps it; nothing is observed or compared.
 *
 * <p>Whole passes, because a part of a list is not a fair sample of it: battles differ in length
 * and in what a step costs, so a figure taken from the first cases of a list depends on which cases
 * come first. An operation that has started always completes, so every iteration is whole passes,
 * however short its time is set, and every iteration and fork runs the same battles.
 *
 * <p>The score is passes a second; the {@code ticks} counter beside it is steps a second, the
 * figure to compare. Three workloads: the replays of real battles alone on one thread ({@link
 * #replays}), every case on one thread ({@link #allCases}), and every case on four threads ({@link
 * #allCasesFourThreads}), where each thread plays the whole list from its own starting place.
 *
 * <p>The references folder ({@value ReferenceSuite#PROPERTY}) and the game tables are configured as
 * for the reference tests; {@code ./gradlew :conformance:tickBenchmark} sets both.
 */
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@Fork(3)
@Warmup(iterations = 1, time = 6)
@Measurement(iterations = 3, time = 2)
public class TickBenchmark {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  /**
   * A case ready to run: its translated scenario and its horizon.
   *
   * @param plan the translated scenario
   * @param horizon the most steps the case runs
   * @param steps the steps the case ran before anything was measured
   */
  record Prepared(ScenarioPlan plan, int horizon, int steps) {}

  /** The game tables and the cases, read once per fork and shared by its threads. */
  @State(Scope.Benchmark)
  public static class Cases {
    GameTables tables;
    List<Prepared> all;
    List<Prepared> replays;

    @Setup(Level.Trial)
    public void load() throws IOException {
      Path folder =
          ReferenceSuite.configuredDirectory()
              .orElseThrow(
                  () ->
                      new IllegalStateException(
                          "no references folder (" + ReferenceSuite.PROPERTY + ")"));
      tables = GameTables.loadConfigured();
      ReferenceSuite.References references = ReferenceSuite.load(folder);
      // The scenarios name the content they were made for: the steps are only those of the game
      // when the tables are that content's.
      if (!tables.version().equals(references.version())) {
        throw new IllegalStateException(
            "the game tables are of "
                + tables.version()
                + ", the references of "
                + references.version());
      }
      all = new ArrayList<>();
      replays = new ArrayList<>();
      int refused = 0;
      for (ReferenceSuite.Case c : references.cases()) {
        try {
          Prepared prepared = prepare(c, tables);
          all.add(prepared);
          if (c.shape() == ScenarioShape.REPLAY) {
            replays.add(prepared);
          }
        } catch (RuntimeException e) {
          refused++;
        }
      }
      System.out.printf(
          "%ndata version %s: %d of %d cases run (%d refused), %d of them replays;"
              + " a pass is %d steps, of the replays %d%n",
          tables.version(),
          all.size(),
          references.cases().size(),
          refused,
          replays.size(),
          steps(all),
          steps(replays));
    }

    /** The steps of one pass over the cases. */
    private static long steps(List<Prepared> cases) {
      return cases.stream().mapToLong(Prepared::steps).sum();
    }
  }

  /** Where in the list a thread starts its passes. */
  @State(Scope.Thread)
  public static class Start {
    int thread;
    int threads;

    @Setup(Level.Trial)
    public void place(ThreadParams params, BenchmarkParams benchmark) {
      thread = params.getThreadIndex();
      threads = params.getThreadCount();
      // With synchronised iterations a thread runs further operations, here whole passes, while it
      // waits for the others to start and to finish. JMH leaves them out of the measured time, but
      // the steps counter would hold them.
      if (threads > 1 && benchmark.shouldSynchIterations()) {
        throw new IllegalStateException(
            "a run on several threads needs JMH's option -si false: the steps counter would count"
                + " passes outside the measured time");
      }
    }

    /** The index of the thread's first case: the threads are spread evenly over the list. */
    int first(int cases) {
      return (int) ((long) thread * cases / threads);
    }
  }

  /** The steps run, reported as steps a second beside the score. */
  @State(Scope.Thread)
  @AuxCounters(AuxCounters.Type.OPERATIONS)
  public static class Ticks {
    public long ticks;

    @Setup(Level.Iteration)
    public void reset() {
      ticks = 0;
    }
  }

  /** The replays of real battles, on one thread. */
  @Benchmark
  @Threads(1)
  public void replays(Cases cases, Start start, Ticks ticks, Blackhole blackhole) {
    pass(cases.replays, cases.tables, start, ticks, blackhole);
  }

  /** Every case, on one thread. */
  @Benchmark
  @Threads(1)
  public void allCases(Cases cases, Start start, Ticks ticks, Blackhole blackhole) {
    pass(cases.all, cases.tables, start, ticks, blackhole);
  }

  /**
   * Every case, on four threads: battles side by side, on few enough threads to leave a shared
   * machine's other work its cores. Each thread plays the whole list, from its own starting place,
   * so the threads do not all run the same battle at once.
   */
  @Benchmark
  @Threads(4)
  public void allCasesFourThreads(Cases cases, Start start, Ticks ticks, Blackhole blackhole) {
    pass(cases.all, cases.tables, start, ticks, blackhole);
  }

  /**
   * Translates a case's scenario and runs it once, so a case the battle core refuses in a step is
   * known before anything is measured.
   *
   * @throws RuntimeException when the battle core refuses the case
   */
  private static Prepared prepare(ReferenceSuite.Case c, GameTables tables) {
    ScenarioPlan plan;
    try {
      byte[] bytes = Files.readAllBytes(c.reference().resolve("scenario.json"));
      plan = new ReplayScenario(tables, c.shape()).translate(MAPPER.readTree(bytes));
    } catch (IOException e) {
      throw new IllegalStateException("cannot read the scenario of " + c.key(), e);
    }
    return new Prepared(plan, c.ticks(), step(ReplayBattle.build(tables, plan), c.ticks()));
  }

  /**
   * Plays every case of a list once, from the thread's starting place and around the end of the
   * list, counting the steps.
   */
  private static void pass(
      List<Prepared> cases, GameTables tables, Start start, Ticks ticks, Blackhole blackhole) {
    if (cases.isEmpty()) {
      throw new IllegalStateException("the references folder has no case of this workload");
    }
    int first = start.first(cases.size());
    for (int i = 0; i < cases.size(); i++) {
      Prepared prepared = cases.get((first + i) % cases.size());
      Standard1v1Battle battle = ReplayBattle.build(tables, prepared.plan());
      ticks.ticks += step(battle, prepared.horizon());
      // JMH consumes the battle, so none of its steps can be left out.
      blackhole.consume(battle);
    }
  }

  /**
   * Steps a battle until it stops or reaches the horizon.
   *
   * @return the steps run
   */
  private static int step(Standard1v1Battle battle, int horizon) {
    int steps = 0;
    while (steps < horizon && !battle.getBattle().getMode().isOver()) {
      battle.getBattle().step();
      steps++;
    }
    return steps;
  }
}
