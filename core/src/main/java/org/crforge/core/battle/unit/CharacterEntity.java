/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import static org.crforge.core.util.ValidationUtils.checkArgument;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.crforge.core.battle.BattleComponent;
import org.crforge.core.battle.BattleEntity;
import org.crforge.core.battle.TargetLocks;
import org.crforge.core.battle.action.ActionContext;
import org.crforge.core.battle.action.ActionHolder;
import org.crforge.core.battle.action.ActionInstance;
import org.crforge.core.battle.action.ActionOwner;
import org.crforge.core.battle.action.AirToGround;
import org.crforge.core.battle.action.ArcPullToPosition;
import org.crforge.core.battle.action.AttackChain;
import org.crforge.core.battle.action.BattleAction;
import org.crforge.core.battle.action.BlowdartDartSelect;
import org.crforge.core.battle.action.BossBanditAbility;
import org.crforge.core.battle.action.CannonBarrage;
import org.crforge.core.battle.action.CaptureCharacter;
import org.crforge.core.battle.action.ChainAttackHost;
import org.crforge.core.battle.action.Clone;
import org.crforge.core.battle.action.Counter;
import org.crforge.core.battle.action.DamagingPushBack;
import org.crforge.core.battle.action.DashingAttackChain;
import org.crforge.core.battle.action.DoPushbackFromInstigator;
import org.crforge.core.battle.action.FriendCollecting;
import org.crforge.core.battle.action.GhostEvo;
import org.crforge.core.battle.action.GoblinDrillEvoRelocate;
import org.crforge.core.battle.action.GoblinHutLife;
import org.crforge.core.battle.action.GoblinHutLifeState;
import org.crforge.core.battle.action.GroupChain;
import org.crforge.core.battle.action.GuardHost;
import org.crforge.core.battle.action.Knockback;
import org.crforge.core.battle.action.LumberjackGhostWait;
import org.crforge.core.battle.action.MegaKnightUppercut;
import org.crforge.core.battle.action.MegaMinionHeroAbility;
import org.crforge.core.battle.action.MusketeerSnipe;
import org.crforge.core.battle.action.NetAttackHost;
import org.crforge.core.battle.action.PopBalloons;
import org.crforge.core.battle.action.ReadyChampionAbility;
import org.crforge.core.battle.action.RunOnResolvedObjects;
import org.crforge.core.battle.action.SetIndicatorOnTarget;
import org.crforge.core.battle.action.ShapeSelectorHost;
import org.crforge.core.battle.action.SpawnResetableAreaEffect;
import org.crforge.core.battle.action.TargetIndicatorAttack;
import org.crforge.core.battle.action.TargetIndicatorHost;
import org.crforge.core.battle.action.Taunt;
import org.crforge.core.battle.action.UseAbility;
import org.crforge.core.battle.action.WarpCharacter;
import org.crforge.core.battle.data.ActionBinding;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.battle.filter.GameObjectFilter;
import org.crforge.core.battle.projectile.CaptureHost;
import org.crforge.core.battle.projectile.CaptureRun;
import org.crforge.core.battle.projectile.ProjectileData;
import org.crforge.core.battle.projectile.ProjectileEntity;
import org.crforge.core.battle.spawn.PlayIdentity;
import org.crforge.core.battle.spawn.SpawnHost;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;
import org.crforge.core.pathfinding.GridEntity;
import org.crforge.core.pathfinding.GridEntityState;
import org.crforge.core.pathfinding.GridMovementQueries;
import org.crforge.core.pathfinding.GridStateSetter;
import org.crforge.core.pathfinding.GridUnitState;
import org.crforge.core.pathfinding.combat.HitPoints;
import org.crforge.core.pathfinding.combat.LevelScaling;
import org.crforge.core.pathfinding.combat.PackedLevel;
import org.crforge.core.pathfinding.combat.ScalingGlobals;
import org.crforge.core.pathfinding.combat.ScalingMode;
import org.crforge.core.pathfinding.grid.CellGrid;
import org.crforge.core.pathfinding.grid.CellTests;
import org.crforge.core.pathfinding.grid.LaneAssignment;
import org.crforge.core.pathfinding.grid.Relocation;
import org.crforge.core.pathfinding.grid.TileMap;
import org.crforge.core.pathfinding.index.SpatialIndex;
import org.crforge.core.pathfinding.math.FixedMath;
import org.crforge.core.pathfinding.move.AttachedParent;
import org.crforge.core.pathfinding.move.DashStart;
import org.crforge.core.pathfinding.move.MovementChain;
import org.crforge.core.pathfinding.move.MovementConfig;
import org.crforge.core.pathfinding.move.MovementRequests;
import org.crforge.core.pathfinding.move.MovementState;
import org.crforge.core.pathfinding.move.MovementVisit;
import org.crforge.core.pathfinding.move.PushbackQueries;
import org.crforge.core.pathfinding.move.PushbackRequest;
import org.crforge.core.pathfinding.move.SingleNodeRoute;
import org.crforge.core.pathfinding.move.SpeedBudget;
import org.crforge.core.pathfinding.move.SpeedConfig;
import org.crforge.core.pathfinding.move.SpeedGlobals;
import org.crforge.core.pathfinding.state.EntityStateVisit;
import org.crforge.core.pathfinding.state.HideHandler;
import org.crforge.core.pathfinding.state.ResumeHelper;
import org.crforge.core.pathfinding.state.StateQueries;
import org.crforge.core.pathfinding.state.StateTimers;
import org.crforge.core.pathfinding.state.StateVisitConfig;
import org.crforge.core.pathfinding.state.StateVisitGlobals;
import org.crforge.core.pathfinding.target.HitQueries;
import org.crforge.core.pathfinding.target.RangeTest;
import org.crforge.core.pathfinding.target.ReferenceSetter;
import org.crforge.core.pathfinding.target.ReferenceValidator;
import org.crforge.core.pathfinding.target.SelectionChain;
import org.crforge.core.pathfinding.target.TargetView;
import org.crforge.core.pathfinding.target.TargetingConfig;
import org.crforge.core.pathfinding.target.TargetingOutcome;
import org.crforge.core.pathfinding.target.TargetingState;
import org.crforge.core.pathfinding.target.TargetingVisit;
import org.crforge.core.pathfinding.target.ValidatorQueries;

/**
 * A walking ground unit: a targeting component in slot 0, a movement component in slot 1 and the
 * entity state visit as its post-hook. A building is one too, without the movement component: it
 * stands where it is placed, and other units treat it as the obstacle a tower is. An air unit is
 * one too, created at its row's flying height, which it keeps: the same code with other layer
 * answers, so it routes to one node, crosses water, and meets in the contact passes only units on
 * its side of height 0.
 *
 * <p>Because the holder runs one whole-list pass per slot, every character has chosen its target
 * for the tick before any character moves, and every character has moved before any character's
 * state visit runs. A character is created deploying and takes no decisions until its deploy
 * countdown, stepped by the state visit, runs out: its targeting component is not visited, and its
 * movement component is, but asks for no route and gets no speed, so only a push can move it.
 *
 * <p>Every state change - the lock the targeting visit requests, the resume, the state visit's
 * transitions - goes through the character's own {@link GridStateSetter}, so stopping empties the
 * route and resuming prepares one at once; taking a reference prepares its route through the same
 * setter, at the moment the reference is stored.
 */
@Fidelity(
    status = FidelityStatus.PARTIAL,
    client = GameVersions.CLIENT_16_635_1,
    note =
        "Settled: targeting in slot 0, movement in slot 1, the state visit as the post-hook, the"
            + " deploy countdown stepping 50 ms per state visit, every state change and route"
            + " preparation going through the unit's own setter, each hit recorded on the"
            + " attacker and landing on its target directly or as the projectiles it launches in"
            + " the same tick, the hit points and damage at the character's level, the removal"
            + " notice dropping a reference to an entity that left and starting the target-lost"
            + " countdown, and the resume that follows; while deploying, no targeting visit, and"
            + " a movement visit that asks for no route and no speed, so only a push moves it;"
            + " while waiting its turn to deploy, neither visit, the state visit counting the"
            + " wait down into the deploying state, which starts the deploy countdown; its death"
            + " switching its movement component off for the rest of the tick; the lane its"
            + " placement works out; a spawned child walking at once or set deploying, its"
            + " registration visit inside the spawning pass and its first-tick immunity; a"
            + " building standing without a movement component while it deploys, held by the"
            + " building reference battles, among them card_Tombstone; a row swap taking the new"
            + " row's radius, mass, speed and targeting columns at once, the reference cleared"
            + " raw and a kept target stored again through the setter, held by"
            + " BattleChangeDataTest; the starting-attack row queued on the character at the"
            + " first attack step, at each hit and on a new reference in range, running in its"
            + " phase-2 pass, and the attack sequence entry at the index launching in place of"
            + " the row's projectile, held by the reference battle evo_archer_vs_musketeer; a"
            + " continuous-damage attacker's ramp, the index the window its attack timer has"
            + " reached on every attack step, reset for a new reference or none, as a stun drops"
            + " it, and as its reference's shield breaks, kept through its reference's death, and"
            + " its range 500 less while it walks, to itself and to the rest of the battle, held"
            + " by status_inferno_tower_retarget_skeletons_giant,"
            + " status_inferno_tower_ramp_zap_reset, status_inferno_dragon_ramp_retarget_stun and"
            + " card_MightyMiner_until_stop; a spawned child without a speed standing, and one"
            + " without hit points deploying, as the bottle of card_RageBarbarian does; a death"
            + " spawn child put on the dying unit and flown back to its ring point in steps of"
            + " 250, held by golem_death_pushes_minipekka_pekka; and an object without hit points"
            + " running its death slot as its deploy ends and leaving at the next cleanup, held"
            + " by giant_skeleton_bomb_pushes_knight; a building's deploy ending in the standing"
            + " state through the resume, its targeting from the next tick and its attacks as a"
            + " tower's, the minimum range with the collision radius added, the lifetime decay in"
            + " the third component pass from the tick after the deploy and its death with the"
            + " death slot and no death handler, and the live spawner from the deploy end - its"
            + " timer, its waves and its children in front - held by card_Cannon, card_Tombstone,"
            + " card_GoblinHut and card_Mortar; a walking unit's own spawner, stepping from its"
            + " deploy end whether it walks or attacks, its waves on the ring turned by its angle"
            + " shift and facing, held by card_Witch and card_DarkWitch; a card play's riders,"
            + " made as the unit starts deploying and queued ahead of it, placed around it a tick"
            + " behind, untouchable, untargetable and out of collisions, targeting and attacking"
            + " on their own, and let go in the cleanup that removes their parent, their death"
            + " slot run and themselves removed in that cleanup, held by card_GoblinGiant; the"
            + " combat gate at the state visit's tail, which drops a dead character's reference"
            + " and switches its targeting off, held by every reference battle's death ticks; its"
            + " buffs scaling its speed budget and its attack timer, held by card_Rage,"
            + " spell_rage_into_push, card_Zap and card_Poison, and the follower's step, held by"
            + " card_Clone and spell_clone_into_push, the deploy step and the spawner's rate,"
            + " which no run holds; a clone made by a Clone - 1 hit point of 1, the shield it"
            + " keeps, the Clone's level, the buffs it copies, its clone state with its targeting"
            + " off and its reference kept, its move apart from its original and the resume that"
            + " ends it - held by card_Clone, spell_clone_into_push and"
            + " card_item_clone_goblins_minions, and a clone's death spawns made clones, not held"
            + " by a recorded battle; an air unit created at its flying height and keeping it,"
            + " its layer answered from it - one route node, the flat endpoint rank, flight over"
            + " water, contact only with units on its side of height 0, targets by the"
            + " validator's air and ground pairing, projectiles from its height - held by"
            + " card_Minions, troops_air_vs_air_targeting, card_Balloon,"
            + " troops_hog_and_balloon_pass_defenders, troops_lavahound_and_giant_skeleton_deaths"
            + " and card_BabyDragon; a charge built by the steps it walks, its doubled speed, its"
            + " strike-now byte landing the first hit at once and that hit's special damage, held"
            + " by card_Prince, card_DarkPrince and status_zap_stuns_prince_charge, and the byte"
            + " cleared as the targeting component is switched off, the charge left as it is,"
            + " held by prince-jump-zap-v1; a river jump"
            + " over the water its route crosses, from the node before the water to the first"
            + " land cell beyond it at its jump speed, held by card_HogRider and"
            + " grid_zap_on_hog_river_jump; a dash, its wind-up standing it still inside its"
            + " ring, its start short of its reference by both radii, its flight at its jump"
            + " speed with its stop in range or its constant time and height, its landing hit on"
            + " its reference or over its radius with a push, its landing hold, its immunity"
            + " while it dashes and after, and the resume when it loses its reference, held by"
            + " card_Assassin, grid_clone_over_bandit_dash and grid_log_over_bandit_dash_end; the"
            + " Golden Knight's chained dash - its ability's gate within its dash range, each"
            + " dash start's count, hit list and first vector, the next dash as it leaves the"
            + " dashing state, the dash end's reset and no push while it dashes - held by the"
            + " reference battles ability_golden_knight, card_GoldenKnight and tv_replay_019, its"
            + " tenth dash and the stop at a crown tower by GoldenKnightChargeTest, while the"
            + " later of two equally near objects, the forward test and the reset as the"
            + " targeting component is switched off are held by no run; a card play's rider that"
            + " targets troops only, its buff priority fed, held by card_RamRider and"
            + " golden-gaps-v1/ram_rider_vs_knights; an elixir collector's payout to its king,"
            + " held at the cap and paid once the king can take it, and an Elixir Golem's death"
            + " paying the killing side, held by cg_elixir_collector_played,"
            + " card_Elixir_Collector and card_ElixirGolem (the carry a payout leaves when the"
            + " spawn step does not divide the generation time is held by no run); the building's"
            + " targeting and attack there rest on the verified translations, not on a recorded"
            + " battle. The Kamikaze hit's end, the unit's kill of itself after its hit, is held"
            + " by card_BattleRam, card_FireSpirits, card_Wallbreakers and card_IceSpirits; a"
            + " Kamikaze row with a time, its hit killing nothing and its state visit draining it"
            + " from that tick, and a flying row's direct path to its attack range from its"
            + " reference, held by card_SkeletonBalloon and evo_skeletonballoon_vs_musketeer."
            + " Hovering over the river, the buff while not attacking - taken at its creation,"
            + " off in the state visit of a hit's tick, back after its row's time once its attack"
            + " ends - and its answer to an asker while invisible, held by card_Ghost and"
            + " evo_ghost_vs_musketeer; the same with a row time of 50, the buff back the tick"
            + " its attack ends and the hits it takes before its first hit reduced, held by"
            + " knight_evolved_third_play; an area effect after each direct hit, held by"
            + " card_BattleHealer and"
            + " random_battle16_s0025. A buff while not attacking whose row has no range gate,"
            + " taken off in the state visit of the hit that kills the unit and kept by a unit an"
            + " area kills, held by card_SuspiciousBush and random_battle16_s0004. A hiding"
            + " building's deploy end running the combat gate and its targeting visit, its hide"
            + " counter, hidden only at its hide time, its targets kept with no range extension"
            + " as a building's, and its hidden answer to every asker but an area effect that"
            + " reaches hidden units, whose damage and buff get through, held by card_Tesla and"
            + " grid_snowball_on_hidden_tesla. A hiding building's actions as it starts to hide"
            + " and as it rises, scheduled on itself and run in its phase-3 pending pass, held by"
            + " evo_tesla_vs_giant and evo_tesla_ring_giant_musketeer; their cause, itself, which"
            + " the evolved Tesla's ring does not read, by no run. Refused for a clone: a"
            + " building with hit points, a unit whose hit destroys it and whose projectile or"
            + " area effect would spawn or run an action, a carrier's rider running an"
            + " air-to-ground action, and a clone a Clone reaches. A champion, a hero form among"
            + " them, is cloned as any unit, held by BattleChampionCloneTest. A clone of a unit"
            + " still deploying: a carrier's clone set up before its"
            + " countdown, making no riders, its riders' clones with theirs, held by"
            + " clone-refusals-v1/carrier_clone_deploying; a Mega Knight's clone entering the"
            + " deploying state without its push, held by clone-refusals-v1/mk_clone_deploying."
            + " A clone its lifetime drain kills in its registration visit, its move apart"
            + " listed but starting no move and its original moving apart alone, held by"
            + " clone-refusals-v1/kamikaze_clone_demolisher. A clone of a row with a cloned"
            + " version, of that"
            + " row at its rarity, its runs left to the unit and the unit's buffs written over its"
            + " own, is held by four recorded battles not yet in the reference set: the evolved"
            + " Ghost, the evolved Wizard with its shield up and broken, and the evolved Barbarians;"
            + " its own row's starting action, scheduled as the fold starts it, by none. A clone's"
            + " death spawn with a"
            + " deploy time, a clone made deploying - 1 hit point of 1, its countdown as any"
            + " unit's, out of collision until it ends, hit by an area while it deploys - is held"
            + " by two recorded battles not yet in the reference set, a Goblin Giant's clone"
            + " killed over its riders by Arrows and by a Zap. Held by no run: a spawner's start time other than 0, the not-attacking countdown held"
            + " outside the attacking state by a reference within the attack range or by the"
            + " touch test, a top-side building's in-front point, a Kamikaze end after a"
            + " cancelled hit, and the facing a death-spawned child takes with a deploy time. A"
            + " reflecting unit's reflect, the Electro Giant's: the buff on every reflected hit"
            + " and the damage once per attack, onto the character, building or tower behind a"
            + " hit, or a projectile's root, inside its reach, held by"
            + " golden-gaps-v1/electro_giant_struck_by_knights and card_ElectroGiant; an area"
            + " effect's typed hit on it (a Zap, a Freeze, an Electro Wizard's deploy zap),"
            + " which strikes nothing back, held by recorded battles not yet in the reference"
            + " set; a typed hit a character deals, a kill by a killer or a character's buff"
            + " damage on it, and a reflect inside a reflect, are refused. A target indicator attack's run, the Goblin Machine's rocket: its"
            + " targeting component off while it deploys, its ring query, signals and shots, and"
            + " its turn toward its reference at each attack start, which only such a unit takes,"
            + " held by card_GoblinMachine and random_battle16_s0025; a clone running one, its"
            + " signal and rocket taking the clone's mark, held by gm_clone_rocket_giant,"
            + " gm_clone_rocket_building, gm_clone_zapped_signal_up and gm_clone_rocket_captured;"
            + " a turn toward no reference is refused. A lane switch, the Mighty Miner's: across"
            + " to the mirror of its position, hidden and routing at its own speed, the"
            + " projectiles aimed at it dropped, its re-deploy on arrival dropping its reference,"
            + " and the bomb it leaves on its spot, held by ability_mighty_miner,"
            + " filter_freeze_over_mightyminer_lane_switch and"
            + " grid_rage_over_miner_tunnel_and_lane_switch; a spell passing it by and the edge's"
            + " clamp by unit tests alone; a row that stays visible across, and a deploy time for"
            + " the character left behind, are refused. The Monk's ability: its effect run inside"
            + " the state visit, before the cast's end is tested, its buff against damage and"
            + " pushes, the area effect that follows it and deflects enemy projectiles, and its"
            + " follow-up state, the targeting component off with the reference kept and the"
            + " ability's tags on from the next tick, held by ability_monk and"
            + " random_battle16_s0048; the tags and the refused push by BattleMonkTest. The"
            + " Skeleton King's souls: one for each death the death slot's notice tells it of, of"
            + " either side, not a clone, a building or a row that ignores resurrection, wherever"
            + " it falls, spent with its area effect's lifetime as the ability fires, held by"
            + " ability_skeleton_king, card_SkeletonKing and random_battle16_s0035; a King no"
            + " controller follows collecting none, held by every reference battle with deaths"
            + " and no Skeleton King, among them card_Tombstone; the cap and the deaths that"
            + " count none by BattleSkeletonKingTest; a clone of a King, which collects none, by"
            + " no run. Refused: the columns its row sets that the battle does not model (a"
            + " shield's push or action as it breaks, hiding before its first hit, the actions as"
            + " a hiding row rises and starts to hide, a buff at a share of its hit points, a"
            + " completed charge's action, a dash's contact damage, fixed distance, area effect"
            + " or closing action, a limit on the elixir it makes, a spawner's launches, second"
            + " and third characters, limit, push and deploy for its children, a fixed priority"
            + " for them), a charge on a unit that fires, a Kamikaze hit's end on a unit carrying"
            + " a death-spawn buff or a shield, a Kamikaze drain on a unit without hit points or"
            + " with a shield, a lifetime's death with a death action, an attack sequence whose"
            + " mode moves the index itself other than a continuous-damage attacker's or whose"
            + " entries set more than a projectile, a damage and such an attacker's windows, a"
            + " morph of a unit such an attacker references, an action run as it attacks, and a"
            + " row that attaches riders placed directly, spawned or waiting its turn, a buff"
            + " applied to a rider other than through its parent, a rider whose parent may not"
            + " attack, and a swap that builds or frees the movement component or reaches a"
            + " lifetime, a spawner, a building or a flying row (but one flying at the same"
            + " height), a champion, another deploy time, a charge, a river jump (but one alike)"
            + " or a dash; a shot whose projectile sets a column its flight or impact does not"
            + " model; and a buff a character's targeting passes over, applied to anyone. Not"
            + " modelled yet: the registration visit of a unit a card play creates, which meets"
            + " an empty index, the hit-points visit's dedupe expiry, and the columns its data"
            + " does not carry: the stop time after an attack and the ones that restrict what a"
            + " unit may target beyond buildings only, which it carries. Traced on client"
            + " 16.635.1 and held by no reference yet: the cost of an ability use with"
            + " RefundUntilDelivered carried until an ActionAbilityDelivered clears it, and given"
            + " back to the unit's side as it leaves the live list. Refused: a building paid for"
            + " such an ability.")
public class CharacterEntity extends WorldEntity {

  /** Slot of the targeting component. */
  public static final int TARGETING_SLOT = 0;

  /** Slot of the movement component. */
  public static final int MOVEMENT_SLOT = 1;

  /** Slot of the hit-points component, whose visit runs the lifetime decay. */
  public static final int HIT_POINTS_SLOT = 2;

  /** The length the targeting visit's turn scales the facing to. */
  private static final int FACING_LENGTH = 256;

  /** How far beyond its attack range a dash's single landing hit still reaches its reference. */
  private static final int DASH_HIT_EXTENSION = 500;

  /** Where a landing hold starts; the state visit adds 50 a visit until the landing time. */
  private static final int LANDING_HOLD_START_MS = 50;

  /** The follower's time step before the buffs scale it. */
  private static final int FOLLOWER_STEP = 100;

  /** The deploy countdown's step before the buffs scale it, for a row whose speed scales it. */
  private static final int DEPLOY_STEP_MS = 50;

  /** The working state of the character's two components and its state visit. */
  @Getter private GridUnitState unit;

  /**
   * What a pushback request asks of the character: whether its row ignores pushback, whether a buff
   * it carries does, whether it is hidden, and the dash wind-up its targeting component runs, which
   * a pushback breaks off.
   */
  private final PushbackQueries pushbackQueries =
      new PushbackQueries() {
        @Override
        public boolean ignoresPushback() {
          return getData().ignorePushback();
        }

        @Override
        public boolean buffRefusesPushback() {
          return getBuffs().ignoresPushBack();
        }

        /** Tells the world's observers of the pushback; nothing in the battle hears of it. */
        @Override
        public void pushbackStarted(int directionX, int directionY) {
          world.getEvents().pushbackStarted(CharacterEntity.this, directionX, directionY);
        }

        /**
         * The character's own hidden test: a request that does not reach hidden units refuses one
         * that waits its turn to deploy, tunnels, routes underground or hides, whatever gates the
         * caller lifts.
         */
        @Override
        public boolean hidden() {
          return CharacterEntity.this.hidden();
        }

        /** The running wind-up, read only while the targeting component is on; else none. */
        @Override
        public int dashWindupMs() {
          return isActive(TARGETING_SLOT) ? unit.targeting().getDashWindupMs() : 0;
        }

        /**
         * A pushback that lands during a dash wind-up resumes the character (moving when it may
         * hold a route, else standing), so a unit still showing its last attack walks while it is
         * pushed, and then ends its dash chain. The wind-up itself is left running: the dash starts
         * when it runs out, as it would have without the pushback.
         */
        @Override
        public void resumeDashWindup() {
          resume();
          if (isActive(TARGETING_SLOT)) {
            dashReset();
          }
        }
      };

  /** Applies every state change the character asks for, with the actions the change carries. */
  private final GridStateSetter setter;

  /**
   * What the state visit announced on this step, in order: cleared and refilled by each {@link
   * #postHook()}, so the list is not made anew every step.
   */
  private final List<String> stateCalls = new ArrayList<>();

  /** The targeting component, which a hiding row's deploy end also visits from the state visit. */
  private final TargetingComponent targetingComponent;

  /**
   * The movement budget the last movement visit asked for, in game units per tick; zero when it
   * asked for none, as a standing or deploying character's visit does.
   */
  @Getter private int speedBudget;

  /** True for a spawned character the holder's fold starts as it admits it. */
  private boolean startOnAdmission;

  /** The children linked into this character's group, newest first. */
  private final List<CharacterEntity> group = new ArrayList<>();

  /** The character whose group this one is linked into, or null for none. */
  private CharacterEntity groupSource;

  /**
   * Whether the character is in the group chain of the card that made it: a card that is a group
   * links every unit it makes after the one made before it.
   */
  private boolean chained;

  /** The unit before this one in its card's group chain, or null for the first. */
  private CharacterEntity chainPrevious;

  /** The unit after this one in its card's group chain, or null for the last. */
  private CharacterEntity chainNext;

  /**
   * The spawner's timer: what is left before its next firing, in milliseconds, from its row's start
   * time at placement.
   */
  @Getter private int spawnTimer;

  /** An elixir collector's timer: what it has counted toward its next payout, in milliseconds. */
  @Getter private int collectorTimerMs;

  /** How many children of the current wave the spawner has made. */
  private int spawnWaveMade;

  /**
   * Which of its row's spawn characters the spawner's current wave makes: 0 for SpawnCharacter, 1
   * for SpawnCharacter2, 2 for SpawnCharacter3. It moves on, in turn over the rows set, as a wave
   * is complete.
   */
  private int spawnRowTurn;

  /**
   * How many firings a limited spawner has left, from its row's limit at placement; 0 for a spawner
   * without a limit, which never counts it.
   */
  private int spawnsLeft;

  /** True once a limited spawner's row has it leave as its firings are spent. */
  private boolean destroyedAtLimit;

  /** The character this one rides on, or null while it rides on none. */
  @Getter private CharacterEntity parent;

  /** Its angle on its parent's ring as it was made, which gives its share of the arc it sits on. */
  @Getter(AccessLevel.PACKAGE)
  private int attachAngle;

  /** The characters riding on this one, in the order they were made. */
  private final List<CharacterEntity> riders = new ArrayList<>();

  /** True once it has been let go by its parent, which removes it at the same cleanup. */
  private boolean released;

  /** True when its charge was complete at the end of its last movement visit. */
  private boolean charged;

  /**
   * The countdown to its buff while it is not attacking, in milliseconds: one tick from each hit,
   * its row's time from the end of each attack, counted down by the state visit while it neither
   * attacks nor has a reference in its attack range.
   */
  @Getter private int notAttackingTimerMs;

  /**
   * True once a Kamikaze row's hit has ended: from then on the state visit of a row with a Kamikaze
   * time drains its hit points, and no buff's heal over time reaches the unit.
   */
  @Getter private boolean kamikazeHitEnded;

  /** Milliseconds its buff while it is not attacking lasts when it is created with it. */
  private static final int START_BUFF_TIME_MS = 100_000;

  /** Milliseconds its buff while it is not attacking lasts when its countdown gives it. */
  private static final int NOT_ATTACKING_BUFF_TIME_MS = 180_000;

  /** Milliseconds its countdown is set to by a hit, one tick. */
  private static final int HIT_NOT_ATTACKING_MS = 50;

  /**
   * The character's answers to its movement pass's requests: a state change goes to its state
   * setter at once, and a completed charge is told to the world's observers and schedules the
   * action the row runs on it.
   */
  private final MovementRequests movementRequests =
      new MovementRequests() {
        @Override
        public void requestState(int state) {
          int from = getView().getState();
          setter.setState(getView(), state);
          world
              .getEvents()
              .movementStateRequested(CharacterEntity.this, from, getView().getState());
        }

        @Override
        public void chargeCompleted() {
          world
              .getEvents()
              .chargeCompleted(CharacterEntity.this, unit.movement().getChargeProgress());
          runChargeAction();
        }

        @Override
        public void dashLanded() {
          landDash();
        }
      };

  /**
   * The character's dash, for a row with a dash cooldown: its range check and its start. The range
   * check answers no while any buff the character carries pulls (an attraction or a lateral push,
   * as a Tornado's), before the running wind-up's yes, so a pull clears a wind-up and holds the
   * dash back for as long as the buff stays.
   */
  private final SelectionChain.Dasher dasher =
      new SelectionChain.Dasher() {
        @Override
        public boolean inDashRange(TargetView reference) {
          UnitData data = getData();
          if (getBuffs().pulls()) {
            return false;
          }
          if (unit.targeting().getDashWindupMs() > 0) {
            return true;
          }
          if (SpeedBudget.speedModifier(getBuffs().speedPercents(), data.speed()) < 1) {
            return false;
          }
          return RangeTest.rangeTest(
              reference,
              getView().getX(),
              getView().getY(),
              data.dashMaxRange(),
              data.collisionRadius() + data.dashMinRange(),
              false);
        }

        @Override
        public void startDash(int x, int y, int radius) {
          GridEntity view = getView();
          int fromX = view.getX();
          int fromY = view.getY();
          TargetView reference = unit.targeting().getReference();
          DashStart.start(
              view,
              isActive(MOVEMENT_SLOT) ? unit.movement() : null,
              unit.movementConfig(),
              x,
              y,
              radius,
              1,
              world.getGrid().getWidth(),
              world.getGrid().getHeight(),
              setter);
          world.getEvents().dashStarted(CharacterEntity.this, reference, fromX, fromY, x, y);
        }
      };

  /**
   * Creates a character at its deploy position, deploying.
   *
   * @param world the battle's shared arena state
   * @param data the character's published columns; only ground units and buildings are supported
   * @param name the character's unique name within the battle
   * @param side the side that owns the character
   * @param x deploy position in game units
   * @param y deploy position in game units
   * @param level the character's level, counted from 1
   */
  public CharacterEntity(
      BattleWorld world, UnitData data, String name, int side, int x, int y, int level) {
    this(world, data, name, side, x, y, level, -1, -1);
  }

  /**
   * Creates a character as a card play places it: in the lane the play gives it, and either
   * deploying or waiting its turn to deploy.
   *
   * @param world the battle's shared arena state
   * @param data the character's published columns; only ground units and buildings are supported
   * @param name the character's unique name within the battle
   * @param side the side that owns the character
   * @param x position in game units
   * @param y position in game units
   * @param level the character's level, counted from 1
   * @param lane the lane the play gives it, or -1 for the lane of the road nearest to it
   * @param waitMs how long it waits before it starts deploying, or -1 to deploy at once
   */
  public CharacterEntity(
      BattleWorld world,
      UnitData data,
      String name,
      int side,
      int x,
      int y,
      int level,
      int lane,
      int waitMs) {
    super(
        world,
        data,
        createView(world.getTileMap(), data, name, side, x, y),
        targetingConfig(data),
        level);
    if (!data.unmodelledColumns().isEmpty()) {
      throw new UnsupportedOperationException(
          data.name() + " sets columns the battle does not model: " + data.unmodelledColumns());
    }
    refuseAttack(data);
    world.getSpawns().characterMade();
    // The level setter copies the spawner's start time into its timer, and its limit into the
    // count of firings it has left.
    this.spawnTimer = data.spawnStartTimeMs();
    this.spawnsLeft = data.spawnLimit();

    GridEntity view = getView();
    // A building of the characters table asks the battle, each time its contact is asked, whether
    // another building stands beside it.
    view.setBesideBuildingQuery(
        () -> getData().characterBuilding() && world.getSpawns().besideAnotherBuilding(this));
    TargetingState targeting = getTargeting();
    targeting.setMovementComponentActive(data.hasMovementComponent());
    this.unit =
        new GridUnitState(
            view,
            MovementState.forSide(side, x, y),
            targeting,
            new StateTimers(),
            // The movement config's flying height is read only with direct paths, which send a
            // flying unit straight at the point at its attack range from its reference; its stop
            // and wait make the follower walk in bursts, its charge range builds the charge, its
            // jump leaps the river and gives a dash its height, its constant dash time times a
            // dash, and hovering lets its route cross water.
            MovementConfig.forGroundUnit(data.stopMovementAfterMs(), data.waitMs())
                .withFlight(data.flyingHeight(), data.flyDirectPaths())
                .withCharge(data.chargeRange())
                .withJump(data.jumpEnabled(), data.jumpHeight())
                .withDashConstantTime(data.dashConstantTimeMs())
                .withSpawnPathfindSpeed(data.spawnPathfindSpeed())
                .withIngamePathfindSpeed(data.ingamePathfindSpeed())
                .withEntersWaterWhileSpawnPathfinding(data.spawnPathfindMorph() != null)
                .withHovering(data.hovering()),
            speedConfig(data),
            StateVisitConfig.forGroundUnit(data.deployTimeMs())
                .withDash(data.dashLandingTimeMs(), data.dashImmuneToDamageTimeMs())
                .withSpawnPathfindMorph(data.spawnPathfindMorph() != null)
                .withIngamePathfindArrival(data.ingamePathfindStopDeploys())
                .withHidesWhenNotAttacking(data.hidesWhenNotAttacking())
                .withAbility(
                    data.ability() != null ? data.ability().gameTagsWhileAbilityActive() : 0L),
            getSelection(),
            getTargetView());
    this.setter =
        new GridStateSetter(
            view,
            unit.movement(),
            targeting,
            this::movementChain,
            data.deployTimeMs(),
            unit.movementConfig());
    // The setter reaches the targeting component through its switch: one switched off is not there.
    setter.setTargetingSwitchedOn(() -> isActive(TARGETING_SLOT));
    // A buff may give a row without a charge range one, which the setter's charge reset reads.
    setter.setChargeRangeFromModifiers(() -> getBuffs().overrideChargeRange());
    // A unit with an ability casts through its setter, which seeds the cast's countdowns and ends a
    // change into or out of the cast with the combat gate.
    // A unit whose dashes chain starts its chain's next dash, or ends the dash, as it leaves the
    // dashing state.
    if (data.dashCount() >= 1) {
      setter.setDashExit(
          new GridStateSetter.DashExit() {
            @Override
            public boolean chain(int newState) {
              return chainDash(newState);
            }

            @Override
            public void end() {
              dashReset();
            }
          });
    }
    if (data.ability() != null) {
      setter.setCasting(
          new GridStateSetter.Casting(
              unit.timers(),
              data.ability().castTimeMs(),
              data.ability().triggerDelayMs(),
              false,
              this::stateTailGate,
              data.ability().abilityStateDurationMs(),
              this::abilityFired));
      if (data.ability().castOrientationExpression() != null) {
        setter.setCastOrientation(this::castOrient);
      }
    }
    // Going underground or across the arena, the unit is dropped by every projectile aimed at it.
    setter.setPathfindEntry(() -> world.pathfindEntered(this));
    // Every other change of state ends with the combat gate on the targeting component's own
    // switch, wherever it is asked for.
    setter.setTailGate(() -> combatGate(isActive(TARGETING_SLOT), setter::prepareRoute));
    // An ability that switches lanes sends the unit into the in-game pathfinding state, whose
    // arrival ends with the combat gate on the targeting component's own switch.
    if (data.ability() != null && data.ability().switchLanes()) {
      setter.setIngamePathfindExitGate(
          () -> combatGate(isActive(TARGETING_SLOT), setter::prepareRoute));
    }
    // A row with riders or a push makes them each time it enters the deploying state through its
    // setter, a troop's as a building's: a unit that waited its turn enters it there.
    if (data.spawnAttach() || data.pushesOnDeploy()) {
      setter.setDeployingEntry(this::enteredDeploying);
    }
    // A hook's states switch its components, check its reference and its cell, and end with the
    // combat gate.
    setter.setFollowing(new HookStates());
    // Who may select, hit or buff it is its own answer, asked with the asker.
    getTargetView().setAcceptance(this::accepts);
    // A row untargetable when spawned starts with the immunity of a death spawn's children, set by
    // the constructor whatever makes it.
    if (data.untargetableWhenSpawned()) {
      startSpawnImmunity();
    }
    // Leaving the attacking state starts the countdown to a row's buff while it is not attacking.
    if (data.buffWhenNotAttacking() != null) {
      setter.setAttackingExit(() -> notAttackingTimerMs = data.buffWhenNotAttackingTimeMs());
    }
    // The movement component starts tracking a charge for a row with a charge range.
    if (data.chargeRange() != 0) {
      unit.movement().setChargeProgress(0);
    }
    if (lane >= 0) {
      view.setLane(lane);
    }
    if (waitMs >= 0) {
      // Waiting its turn: the elapsed-time field holds the wait, which the state visit counts
      // down; at zero the unit enters the deploying state, whose countdown the setter seeds.
      // Its movement component is switched off until then.
      view.setState(GridEntityState.WAITING_TO_DEPLOY);
      view.setDeployCountdown(0);
      view.setDelay(waitMs);
      view.setMovementActive(false);
    }
    checkArgument(
        !data.building() || waitMs < 0,
        () -> data.name() + " is a building, whose wait to deploy is not modelled");
    unit.selection().setStateSetter(setter);
    if (data.onStartingAttackAction() != null) {
      // The visit asks for it on the first attack step and on each step that completes a hit, the
      // setter on a new reference already in range; either way it is queued on the character, the
      // character as its cause, and runs in its phase-2 pending pass of the tick.
      unit.selection().setOnStartingAttack(this::startingAttack);
    }
    // The visit's turn writes the facing a target indicator attack's shot reads.
    unit.selection().setTurn(this::turnToward);
    unit.selection().getOutcome().setRoutePreparer(setter::prepareRoute);
    if (data.dashCooldown() > 0) {
      unit.selection().setDasher(dasher);
    }

    targetingComponent = new TargetingComponent();
    attach(targetingComponent);
    if (data.hasMovementComponent()) {
      attach(new MovementComponent());
    }
    if (getHitPoints() != null) {
      attach(new HitPointsComponent());
    }
    // The level setter's tail: the row's starting buff, then its buff while not attacking.
    if (data.startingBuff() != null) {
      world.startingBuff(this);
    }
    startNotAttacking();
  }

  /**
   * The level setter's tail for a row with a buff while it is not attacking: the buff at once, for
   * 100,000 ms, from the character itself at its level and for its side, when the row starts with
   * it; otherwise the countdown loaded with the row's time.
   */
  private void startNotAttacking() {
    UnitData data = getData();
    if (data.buffWhenNotAttacking() == null) {
      return;
    }
    if (data.startWithBuffWhenNotAttacking()) {
      world.notAttackingBuff(this, START_BUFF_TIME_MS);
    } else {
      notAttackingTimerMs = data.buffWhenNotAttackingTimeMs();
    }
  }

  /**
   * The state visit's section for a row with a buff while it is not attacking. While it attacks, a
   * countdown a hit set is counted down and at 0 the buff's instances are taken off: a hitting unit
   * loses the buff in the state visit of its hit's tick, unless that hit was cancelled for
   * distance, which sets no countdown. Otherwise, unless its reference is within its attack range,
   * the countdown runs while the buff is not listed - on its first visit too - and at 0 the buff is
   * applied for 180,000 ms, from the character itself at its level.
   */
  private void notAttackingSection() {
    String buff = getData().buffWhenNotAttacking();
    if (buff == null) {
      return;
    }
    GridEntity view = getView();
    if (view.getState() == GridEntityState.ATTACKING) {
      if (getBuffs().carries(buff) && notAttackingTimerMs >= 1) {
        notAttackingTimerMs -= HIT_NOT_ATTACKING_MS;
        if (notAttackingTimerMs <= 0) {
          notAttackingTimerMs = 0;
          getBuffs().removeRow(buff);
        }
      }
      return;
    }
    TargetingState t = getTargeting();
    TargetView reference = isActive(TARGETING_SLOT) ? t.getReference() : null;
    // A row with the range gate holds the countdown while the reference is within its attack
    // range; a row without it, while the unit touches the reference within half its sight range.
    if (reference != null
        && (getData().buffWhenNotAttackingUseAttackRange()
            ? RangeTest.referenceInRange(t, reference, 0)
            : RangeTest.touch(t, reference))) {
      return;
    }
    if (getBuffs().carries(buff)) {
      return;
    }
    if (notAttackingTimerMs > 0 || view.getDelay() == 0) {
      notAttackingTimerMs -= HIT_NOT_ATTACKING_MS;
      if (notAttackingTimerMs <= 0) {
        notAttackingTimerMs = 0;
        world.notAttackingBuff(this, NOT_ATTACKING_BUFF_TIME_MS);
      }
    }
  }

  /**
   * A hit its tags let through and not cancelled for distance sets the countdown of a row's buff
   * while not attacking to a tick; a hit cancelled for distance leaves the countdown, and the buff,
   * as they were.
   */
  @Override
  protected void hitAllowed() {
    if (getData().buffWhenNotAttacking() != null) {
      notAttackingTimerMs = HIT_NOT_ATTACKING_MS;
    }
  }

  /**
   * Creates a character as a spawn creates it: in the lane of its own position and, as the level
   * setter leaves a unit with a speed, walking at once with every component on. The spawner then
   * sets it deploying when its row asks.
   *
   * @param world the battle's shared arena state
   * @param data the child's published columns; only ground units are supported
   * @param name the child's unique name within the battle
   * @param side the side that owns the child, its source's
   * @param x position in game units, already inside the arena
   * @param y position in game units, already inside the arena
   * @param level the child's level, counted from 1
   */
  static CharacterEntity spawned(
      BattleWorld world,
      UnitData data,
      String name,
      int side,
      int x,
      int y,
      int level,
      PlayIdentity identity) {
    return spawned(world, data, name, side, x, y, level, -1, identity);
  }

  /**
   * Creates a character as a spawn creates it, in a lane its spawner works out for it, and
   * otherwise as {@link #spawned(BattleWorld, UnitData, String, int, int, int, int)} does.
   *
   * @param world the battle's shared arena state
   * @param data the child's published columns; only ground units are supported
   * @param name the child's unique name within the battle
   * @param side the side that owns the child, its source's
   * @param x position in game units, already inside the arena
   * @param y position in game units, already inside the arena
   * @param level the child's level, counted from 1
   * @param lane the lane the spawner gives it, or -1 for the lane of the road nearest to it
   */
  static CharacterEntity spawned(
      BattleWorld world,
      UnitData data,
      String name,
      int side,
      int x,
      int y,
      int level,
      int lane,
      PlayIdentity identity) {
    if (data.spawnAttach()) {
      throw new UnsupportedOperationException(
          data.name() + " is spawned and would make its riders as it deploys, which is not held");
    }
    return made(world, data, name, side, x, y, level, lane, identity);
  }

  /**
   * Creates a Clone's clone of a unit as a spawn creates a character, a row with riders too: a
   * carrier's clone never enters the deploying state, whose entry makes a row's riders, so it makes
   * none of its own and rides the clones of its original's riders instead.
   *
   * @param world the battle's shared arena state
   * @param data the clone's row
   * @param name the clone's unique name within the battle
   * @param side the side that owns the clone
   * @param x position in game units, already inside the arena
   * @param y position in game units, already inside the arena
   * @param level the clone's level, counted from 1
   */
  static CharacterEntity cloned(
      BattleWorld world,
      UnitData data,
      String name,
      int side,
      int x,
      int y,
      int level,
      PlayIdentity identity) {
    return made(world, data, name, side, x, y, level, -1, identity);
  }

  /** A character made as a spawn makes it: walking with a speed, standing without, deployed. */
  private static CharacterEntity made(
      BattleWorld world,
      UnitData data,
      String name,
      int side,
      int x,
      int y,
      int level,
      int lane,
      PlayIdentity identity) {
    CharacterEntity child = new CharacterEntity(world, data, name, side, x, y, level, lane, -1);
    // Its maker hands it its identity as it makes it.
    child.setIdentity(identity);
    // The level setter leaves a unit with a speed walking and one without standing.
    child.getView().setState(data.speed() >= 1 ? GridEntityState.MOVING : GridEntityState.STANDING);
    child.getView().setDeployCountdown(0);
    return child;
  }

  /**
   * Puts a death spawn's child on the dying unit's point and aims it back at its own point on the
   * ring, as a death spawn that pushes its children does: its movement component flies it there in
   * steps of 250, one per movement visit, for as many steps as whole 250s fit in the distance, the
   * first in its registration visit; meanwhile it may not attack.
   *
   * @param fromX the dying unit's point, along the width
   * @param fromY the dying unit's point, along the length
   */
  void flyBackFrom(int fromX, int fromY) {
    MovementState movement = unit.movement();
    GridEntity view = getView();
    int ringX = view.getX();
    int ringY = view.getY();
    movement.setTargetX(ringX);
    movement.setTargetY(ringY);
    view.setX(fromX);
    view.setY(fromY);
    view.setPrevX(fromX);
    view.setPrevY(fromY);
    long dx = ringX - fromX;
    long dy = ringY - fromY;
    movement.setBlockCountdown((int) (FixedMath.isqrt(dx * dx + dy * dy) / DEATH_PUSHBACK_STEP));
    movement.setPushbackBudget(DEATH_PUSHBACK_STEP);
  }

  /** One step of a death spawn child's flight back to its ring point, in game units. */
  private static final int DEATH_PUSHBACK_STEP = 250;

  /**
   * Hands a played unit to its tunnel, as the construction does in place of its start: the level
   * setter has left it walking with no deploy time; it is moved onto its own king tower at its
   * flying height, its movement aimed at the placed point, and set to the spawn-pathfinding state,
   * where it walks its route hidden until it surfaces on the point.
   *
   * @param kingX its king tower's position along the width
   * @param kingY its king tower's position along the length
   * @param pointX the placed point along the width
   * @param pointY the placed point along the length
   */
  void tunnelFrom(int kingX, int kingY, int pointX, int pointY) {
    GridEntity view = getView();
    view.setState(GridEntityState.MOVING);
    view.setDeployCountdown(0);
    view.setX(kingX);
    view.setY(kingY);
    view.setZ(getData().flyingHeight());
    unit.movement().setExplicitX(pointX);
    unit.movement().setExplicitY(pointY);
    setter.setState(view, GridEntityState.SPAWN_PATHFIND);
  }

  /** Sets the character deploying through its own setter, with its row's deploy time. */
  void startDeploying() {
    setter.setState(getView(), GridEntityState.DEPLOYING);
  }

  /**
   * Gives the character a deploy time of the spawn row's own: deploying, unless it is being set up
   * as a clone, and the countdown set to that time exactly.
   */
  void deployFor(int deployTimeMs) {
    if (getView().getState() != GridEntityState.CLONE_SETUP) {
      setter.setState(getView(), GridEntityState.DEPLOYING);
    }
    getView().setDeployCountdown(deployTimeMs);
  }

  /**
   * Starts the first-tick immunity of a spawned child: until its state visit has counted past the
   * attack-finish time, the sixth visit, it refuses every character that asks to target it.
   */
  void startSpawnImmunity() {
    unit.timers().setSpawnImmune(true);
    unit.timers().setSpawnImmuneElapsedMs(0);
  }

  /**
   * A side change starts the first-tick immunity: until its state visit has counted past the
   * attack-finish time, no character may target the character on its new side.
   */
  @Override
  protected void sideSwitched() {
    startSpawnImmunity();
  }

  /** True while the character is a spawned child that may not be targeted yet. */
  public boolean isSpawnImmune() {
    return unit.timers().isSpawnImmune();
  }

  /** Whether a clone keeps a shield its original still has up: so in the standard game. */
  private static final boolean CLONE_PRESERVE_SHIELD = true;

  /**
   * Whether a clone and its original move apart, rather than both one way: so in the standard game.
   */
  private static final boolean CLONE_MOVE_PARENT = true;

  /** True for a clone: one a Clone made, or a child a clone spawned. */
  @Getter private boolean clone;

  /**
   * The souls the unit has collected for its ability's area effect: one for each death it may
   * count, spent and cleared as the ability fires.
   */
  @Getter private int souls;

  /**
   * The cost of a use of an ability row with RefundUntilDelivered, in whole elixir, that rides on
   * the unit paid for until an ActionAbilityDelivered takes it off; 0 for none. The unit gives it
   * back to its side as it leaves the battle.
   */
  @Getter private int undeliveredCost;

  /**
   * Whether the carried cost is its group chain's, from an ability row with
   * RefundUntilGroupDelivered: an ActionAbilityDelivered on any unit of the chain takes it off, and
   * the unit leaving with it hands it on within the chain.
   */
  @Getter private boolean undeliveredGroupCost;

  /**
   * The play that made the unit, by its king's count of card plays before it; -1 for a unit no card
   * play of a match made. A champion's controller follows the copies of its champion one play made,
   * and an ability command finds a copy by it.
   */
  @Getter @Setter private int deployIndex = -1;

  /**
   * Whether a clone whose hit destroys it launches the projectile as the original's lands: one that
   * deals its damage and push and at most applies its target buff, hops on and makes an area effect
   * whose row spawns no character; no character, deflected or projectile spawn and no action.
   */
  private boolean landsAsTheOriginals(ProjectileData shot) {
    if (shot.spawnCharacter() != null
        || shot.deflectedCharacterSpawn() != null
        || shot.spawnProjectile() != null
        || shot.onStartingAction() != null
        || shot.onHitTargetAction() != null
        || shot.onTargetReachedAction() != null
        || shot.actionOnDeflector() != null
        || shot.customDeflectAction() != null) {
      return false;
    }
    return shot.spawnAreaEffectObject() == null
        || world.getRecords().areaEffect(shot.spawnAreaEffectObject()).spawnCharacter() == null;
  }

  /**
   * The clone setter: the character becomes a clone of 1 hit point of 1. Its shield follows the
   * unit it stands for: none when that unit's shield is broken or it has none, its maximum 1 for a
   * row with a shield; otherwise 1 of 1 while its own shield is up, the standard game preserving a
   * clone's shield, and none without one.
   *
   * <p>The setter asks nothing of the row: a building and a unit whose hit destroys it are set up
   * as any unit. A building without hit points, as the barrel a Skeleton Balloon drops, keeps none:
   * only its mark is set, and what it spawns as a clone is a clone too. A unit whose hit destroys
   * it without a projectile, as the Skeleton Balloon itself, ends its hit as any such unit. One
   * whose hit launches a projectile, as the Fire Spirit or the Wall Breaker, launches it at its own
   * level as any such unit does: the game marks that projectile a clone's, and only what the
   * projectile spawns reads the mark, so a projectile that only deals its damage lands as the
   * original's would (see {@link ProjectileData#dealsOnlyDamage()}). So does one that also applies
   * its target buff (the Ice Spirit's freeze), hops on (the Electro Spirit's) or makes an area
   * effect that spawns no character (the Heal Spirit's), as the recordings of each show: the area
   * effect carries the mark in the game, and nothing the recordings show of it changes (see {@link
   * #landsAsTheOriginals(ProjectileData)}).
   *
   * <p>A champion, a hero form among them, is cloned as any unit: its clone keeps the champion's
   * row and ability, but the champion slots follow no clone, so no tap reaches it and a paid
   * ability is requested of the champion alone, and the clone's state changes leave no cast
   * pending.
   *
   * <p>Refused rather than guessed: a building with hit points, whose lifetime the hit points'
   * visit counts differently for a clone; and a unit whose hit destroys it and launches a
   * projectile that spawns a character or a projectile, makes an area effect that spawns a
   * character or runs an action (the evolved Ice Spirit's), whose spawns would be clones and whose
   * action no recording shows for a clone.
   *
   * @param original the unit it stands for, or null for none
   */
  void markClone(WorldEntity original) {
    UnitData data = getData();
    String refused = null;
    if (data.building() && getHitPoints() != null) {
      refused = "a building with hit points";
    } else if (data.kamikaze() && data.hasProjectile() && !landsAsTheOriginals(data.projectile())) {
      refused =
          "a unit whose hit destroys it and launches a projectile that spawns a character or a"
              + " projectile, makes an area effect that spawns a character, or runs an action";
    }
    if (refused != null) {
      throw new UnsupportedOperationException(
          name() + " would be a clone of " + refused + ", which is not modelled");
    }
    clone = true;
    getView().setClone(true);
    HitPoints hp = getHitPoints();
    if (hp == null) {
      return;
    }
    hp.setHitPoints(1);
    hp.setMaximum(1);
    if (original != null
        && original.getHitPoints() != null
        && original.getHitPoints().getShield() == 0) {
      hp.setShield(0);
      hp.setShieldMaximum(hp.getShieldMaximum() > 0 ? 1 : 0);
      return;
    }
    boolean kept = hp.getShield() != 0 && CLONE_PRESERVE_SHIELD;
    hp.setShield(kept ? 1 : 0);
    hp.setShieldMaximum(kept ? 1 : 0);
  }

  /**
   * Takes a new level as a level-changing action gives it (see {@link
   * WorldEntity#changeLevel(int)}), and a clone keeps its mark through it. The level change works
   * out the maximum, both team pools and the shield's maximum at the new level for a clone as for
   * any unit, and its hit points keep their share, which on a clone of 1 of 1 is the whole new
   * maximum. The level-changing action then sets a clone's hit points and maximum back to 1 each (0
   * for one that is 0), and holds its shield and the shield's maximum to at most 1 each, both 0
   * when the shield's maximum was 0 before the change; a shield at 0 stays at 0. The team pools and
   * the damage of the new level are kept. So a clone the evolved Electro Giant's pulse lowers a
   * level hits as one of that level and still dies to its first hit.
   *
   * <p>Refused rather than guessed: a clone's level rising. The action's step after the change does
   * not ask the direction, but no recording holds a rise: the Royal Chef's pancake passes over a
   * unit whose maximum is below 2, the hero Mini P.E.K.K.A. levels up by its ability, which no
   * clone is tapped for, and the evolved Electro Giant's debuff gives the level back only as it is
   * taken off.
   *
   * @param packed the new level, packed
   */
  @Override
  public void changeLevel(int packed) {
    if (clone && effectiveLevel(packed) > effectiveLevel(actionPackedLevel())) {
      throw new UnsupportedOperationException(
          "a clone's level rising, on " + name() + ", is not modelled: no recording holds it");
    }
    HitPoints hp = getHitPoints();
    boolean shieldHeld = hp != null && hp.getShieldMaximum() > 0;
    super.changeLevel(packed);
    if (!clone || hp == null) {
      return;
    }
    hp.setHitPoints(hp.getHitPoints() > 0 ? 1 : 0);
    hp.setMaximum(hp.getMaximum() > 0 ? 1 : 0);
    int held = shieldHeld ? 1 : 0;
    hp.setShield(hp.getShield() > 0 ? Math.min(hp.getShield(), held) : 0);
    hp.setShieldMaximum(hp.getShieldMaximum() > 0 ? Math.min(hp.getShieldMaximum(), held) : 0);
    refreshHitPoints();
  }

  /**
   * The perform's tests of a Clone's action: a unit a Clone passes by, a dead unit and a rider are
   * refused, and the refusal told. A clone the battle does not model is refused outright: one made
   * by anything but an area effect, or of a carrier's rider running an air-to-ground action. A unit
   * still deploying is cloned with its countdown: a carrier's clone is set up before its countdown,
   * so it never enters the deploying state, and a clone that enters it makes its riders, if its row
   * has any, and no push; the entry makes no area object for any unit. A row with a cloned version
   * and the runs are modelled: the clone is made of the cloned version, the runs stay the unit's,
   * and an air-to-ground run is started again on the clone, copied.
   *
   * <p>The perform does not ask whether the unit is a clone itself: a clone it reaches is cloned
   * again. A Clone's area never reaches one, its filter dropping clones, so a clone the action
   * reaches is refused outright too: what the game makes of the clone of a clone is not modelled.
   */
  @Override
  public boolean mayBeCloned(ActionOwner instigator) {
    String reason = null;
    if (getData().ignoreClone()) {
      reason = "ignore clone";
    } else if (!HitPoints.alive(getHitPoints())) {
      reason = "dead";
    } else if (parent != null) {
      reason = "attached";
    }
    if (!(instigator instanceof AreaEffectEntity cause)) {
      throw new UnsupportedOperationException(
          name() + " is cloned by something other than an area effect, which is not modelled");
    }
    if (reason == null && clone) {
      throw new UnsupportedOperationException(
          name()
              + " is a clone a Clone's action reaches, which the game clones again; that is not"
              + " modelled");
    }
    if (reason != null) {
      world.getEvents().cloneRefused(this, reason, cause);
      return false;
    }
    // A carrier's riders are cloned with it, each as a clone of its own, so each is held to the
    // same tests.
    List<CharacterEntity> cloned = new ArrayList<>();
    cloned.add(this);
    if (getData().spawnAttach()) {
      cloned.addAll(riders);
    }
    for (CharacterEntity unit : cloned) {
      // A clone of a unit still deploying takes its countdown and enters the deploying state
      // before its setup, but a carrier's clone, which the creator sets up first: it never enters
      // that state, so it makes no riders of its own. The clone mark is set before the countdown,
      // so a clone's entry makes no push, and the entry makes no area object for any unit, so
      // nothing of the entry is left to test here.
      // The creator tells each run the unit has listed of the clone; every class but the
      // air-to-ground one does nothing with it, so the runs stay the unit's. That one starts its
      // action again on the clone, which copies the unit's run. A rider is never held by one (the
      // run's start refuses a rider), so a rider's run of it is refused, not guessed at.
      if (unit != this) {
        for (ActionInstance run : unit.actionHolder().running()) {
          if (run.getAction() instanceof AirToGround) {
            throw new UnsupportedOperationException(
                unit.name()
                    + " is cloned as a carrier's rider with an air-to-ground action running, which"
                    + " is not modelled");
          }
        }
      }
    }
    return true;
  }

  @Override
  public void makeClone(ActionOwner instigator, Clone action) {
    world.getSpawns().makeClone(this, (AreaEffectEntity) instigator, action);
  }

  /** The row a clone of the character is made of: its own, or the one its row names. */
  UnitData cloneRow() {
    UnitData row = getData();
    return row.clonedVersion() != null ? world.getRecords().unit(row.clonedVersion()) : row;
  }

  /**
   * Sets the character up as a clone, through its setter, and runs the combat gate that ends the
   * change: its targeting component goes off and keeps its reference.
   */
  void enterCloneSetup() {
    setter.setState(getView(), GridEntityState.CLONE_SETUP);
    stateTailGate();
  }

  /**
   * Sets a new clone up as {@link #enterCloneSetup()} does, with the deploy countdown its original
   * has left. The countdown setter puts a unit with a countdown of 1 or more into the deploying
   * state, unless it is already set up as a clone, and then stores the countdown. The creator calls
   * it before the clone's setup, so the clone enters the deploying state and leaves it for its
   * setup with the countdown kept; for an original whose row carries riders it calls it after the
   * setup, so that clone never enters the deploying state, whose entry would make its riders. In
   * the setup the countdown runs down as any unit's, without a resume at 0.
   *
   * @param deployCountdown the original's deploy countdown, in milliseconds
   * @param setupFirst whether the original's row carries riders
   */
  void enterCloneSetup(int deployCountdown, boolean setupFirst) {
    if (setupFirst) {
      setter.setState(getView(), GridEntityState.CLONE_SETUP);
      countDeployFrom(deployCountdown);
    } else {
      countDeployFrom(deployCountdown);
      setter.setState(getView(), GridEntityState.CLONE_SETUP);
    }
    stateTailGate();
  }

  /**
   * The deploy countdown setter: a countdown of 1 or more sets the character deploying unless it is
   * set up as a clone, and the countdown is stored as given.
   */
  private void countDeployFrom(int deployCountdown) {
    if (deployCountdown >= 1 && getView().getState() != GridEntityState.CLONE_SETUP) {
      setter.setState(getView(), GridEntityState.DEPLOYING);
    }
    getView().setDeployCountdown(deployCountdown);
  }

  /**
   * Starts the character's move apart from its clone or original: a run listed on its own holder,
   * toward the point the clone distances away along each axis, in steps of 500 - back toward its
   * own side for a clone, forward for the original - kept inside the arena. The point is its
   * explicit destination and its route the point's single cell. The run steps 50 ms a visit of the
   * run pass, from the next tick on; at the clone duration it resumes the character, still set up
   * as a clone, and finishes.
   *
   * <p>The run is listed whatever the character's state, a dead clone's too; its start then takes
   * the movement component only while it is switched on, and for a character without one on (a
   * clone its registration visit has killed) it sets no point and no route: nothing moves, and the
   * run steps on as any.
   *
   * @param fromX the original's position, along the width
   * @param fromY the original's position, along the length
   * @param action the Clone's action
   */
  void startCloneMove(int fromX, int fromY, Clone action) {
    actionHolder().list(new CloneMove(action));
    if (!getView().isMovementComponent() || !getView().isMovementActive()) {
      return;
    }
    int direction = CLONE_MOVE_PARENT && !clone ? -1 : 1;
    // The side whose team answers 1, the bottom one, moves the other way.
    if ((side() & 1) == 0) {
      direction = -direction;
    }
    int step = direction * TileMap.CELL_UNITS;
    int width = world.getGrid().getWidth();
    int height = world.getGrid().getHeight();
    SpeedGlobals globals = SpeedGlobals.standard();
    int x = clampInto(globals.cloneDistanceX() * step + fromX, width * TileMap.CELL_UNITS - 1);
    int y = clampInto(globals.cloneDistanceY() * step + fromY, height * TileMap.CELL_UNITS - 1);
    MovementState movement = unit.movement();
    movement.setExplicitX(x);
    movement.setExplicitY(y);
    SingleNodeRoute.set(movement, getView(), unit.movementConfig(), x, y, 1, width, height);
    world.getEvents().cloneMoveStarted(this, x, y);
  }

  /** A coordinate kept between 0 and the arena's last unit. */
  private static int clampInto(int value, int last) {
    return value > 0 ? Math.min(value, last) : 0;
  }

  /** The run of a clone's or its original's move apart, stepped by the run pass. */
  private final class CloneMove extends ActionInstance {

    /** Milliseconds one step adds. */
    private static final int STEP_MS = 50;

    private final int durationMs;

    /** What the steps have counted. */
    private int elapsedMs;

    CloneMove(Clone action) {
      super(action);
      this.durationMs = action.getCloneDurationMs();
    }

    @Override
    protected void update(ActionHolder holder) {
      elapsedMs += STEP_MS;
      if (elapsedMs < durationMs) {
        return;
      }
      // With its deploy countdown still running, the run holds the unit still and waits: it sets
      // NO_MOVE on itself, which the unit carries while the run is listed, and asks again on its
      // next step. The countdown runs down in the setup without a resume, so the run resumes it.
      if (getView().getDeployCountdown() > 0) {
        addTags(getView().getFlagBits().noMove());
        return;
      }
      boolean resumed = getView().getState() == GridEntityState.CLONE_SETUP;
      if (resumed) {
        resume();
      }
      finish();
      world.getEvents().cloneMoveEnded(CharacterEntity.this, resumed);
    }
  }

  /**
   * Starts the character as a direct placement does: its row's starting action, when it has one,
   * built for it and scheduled with the row's own delay, the character as its cause. The placement
   * is outside every pending pass, so an action with no delay waits for the character's phase-1
   * pending pass of the tick, which runs before its first component visit.
   */
  public void start() {
    if (getData().onStartingAction() == null) {
      return;
    }
    startingAction();
  }

  /**
   * Marks a character a spawn made, which the holder admits at its next cleanup's fold: the fold
   * starts it, scheduling its row's starting action then.
   */
  void startOnAdmission() {
    startOnAdmission = getData().onStartingAction() != null;
  }

  @Override
  protected void onRegistered() {
    super.onRegistered();
    if (startOnAdmission) {
      startOnAdmission = false;
      startingAction();
    }
  }

  /** Schedules the row's starting action, built for the character, the character as its cause. */
  private void startingAction() {
    BattleAction starting =
        world.getActions().build(getData().onStartingAction(), world.binding(this));
    actionHolder().schedule(starting, ActionHolder.OWN_DELAY, false, actionHolder());
  }

  /**
   * Takes another character row, as a data-changing action gives it. The target the character's
   * targeting component holds is read first. Then the row is swapped: the maximum hit points come
   * from the new row at the unchanged level and the hit points are kept; the reference is cleared
   * as it stands, with no timer reset and no route; and the collision radius, mass, speed and
   * targeting columns are the new row's from here on, so the next movement visit already moves at
   * the new speed. Those that target the unit read the new row too: a lethal damage on its way no
   * longer drops it for an attacker once its row has a lifetime, as the Goblin Demolisher's
   * kamikaze form has. Last, a target it had is kept unless the row resets it or the validator
   * refuses it, and is then stored again through the setter, which prepares its route; a target
   * given up leaves the attack timing as it was. The new row's starting action does not run.
   *
   * <p>A unit whose targeting component is switched off, as the hero Wizard's is through its cast,
   * reads no target and its component hears of no swap: the reference it holds survives as it
   * stands, whether or not the row resets the target, and the targeting columns are the new row's
   * all the same. A target that dies while it is held is then given up as any other.
   *
   * <p>A walking unit may take a building row without a speed that drains over a lifetime, as the
   * Moving Cannon breaks down: its movement component is freed, it counts as a building, and its
   * hit points drain over the new row's lifetime from its next hit-points visit, what the drain
   * carried kept. A walking unit without a lifetime may take a walking row with one, as the Goblin
   * Demolisher becomes its kamikaze form: it keeps walking, and its hit points drain the same way.
   *
   * <p>A ground unit a ground-to-air run holds in the air may take a row that flies, as the hero
   * Wizard takes its flying row at the height: its layer is the run's FORCE_IS_AIR and its height
   * the run's push, neither of which the swap touches.
   *
   * <p>A champion's slot is found before the swap, on the old row, as the slot that follows the
   * unit; once the row is swapped, a slot whose live copies held the unit works its state out at
   * once, its copies rebuilt from the live list, so a unit on a row the slot does not follow is no
   * copy of it from then on.
   *
   * <p>A ground unit without a movement component may take a ground row with a speed, as the
   * Tombstone hero's passive monster takes its active row as its ability fires: it is given a new
   * movement component, switched on, as a unit with a speed is created with one, and from the next
   * movement visit it walks at the new speed. A unit draining over a lifetime may take a row
   * without one, the same swap: the drain ends at once, the hit points kept. A building without a
   * speed or a lifetime may take another such building row, as the Tombstone hero's dummy breaks.
   * Once a unit has deployed its new row's deploy time is not read, and a row without an ability
   * may follow one with an ability while the unit is not casting.
   *
   * <p>Refused rather than guessed: any other building row, a flying row either side but those, any
   * other swap that builds or frees the movement component or reaches a lifetime, a different
   * rarity, a different deploy time while the unit deploys, another ability, and a row with a
   * shield taken by a unit without a shield maximum. A shield keeps its value, and its maximum is
   * the new row's when that row has a shield; a row without one leaves the maximum as it was, as
   * the hero Dark Prince keeps its shield's maximum on foot, so a heal fills a shield that is still
   * up back to it.
   *
   * @param rowName the name of the new character row
   * @param resetTarget true to give up the target rather than keep it
   */
  @Override
  public void changeData(String rowName, boolean resetTarget) {
    UnitData next = world.getRecords().unit(rowName);
    refuseSwap(next);
    // The slot of the side's king that follows the unit, asked on the old row: none for a clone.
    ChampionController slot = followingSlot();
    TargetingState targeting = getTargeting();
    boolean targetingOn = isActive(TARGETING_SLOT);
    TargetView target = targetingOn ? targeting.getReference() : null;
    boolean becomesBuilding = !getData().building() && next.building();
    boolean startsLifetime = getData().lifeTimeMs() == 0 && next.lifeTimeMs() > 0;
    boolean endsLifetime = getData().lifeTimeMs() > 0 && next.lifeTimeMs() == 0;
    boolean buildsMovement = !hasMovementComponent() && next.hasMovementComponent();
    swapRow(next);
    if (endsLifetime) {
      // The hit points' data hook recomputes the step from the new row, 0 without a lifetime, and
      // zeroes the carried hundredths: the drain ends at once, the hit points left as they are.
      getHitPoints().endDecay();
    }
    if (buildsMovement) {
      // A unit without a movement component that takes a row with a speed is given a new one,
      // switched on: as its creation gives one, with nothing carried over, and nothing else
      // told of it.
      attach(new MovementComponent());
      getView().setMovementComponent(true);
      getView().setMovementActive(true);
      targeting.setMovementComponentActive(true);
    }
    if (startsLifetime && !becomesBuilding) {
      // The drain from the new row's lifetime at the unchanged level, run by the hit-points visit
      // from the next pass.
      getHitPoints()
          .setDecayStep(HitPoints.decayStep(getHitPoints().getMaximum(), next.lifeTimeMs()));
    }
    if (becomesBuilding) {
      // A walking unit that takes a building row without a speed: its movement component is
      // freed, and its hit points drain over the new row's lifetime from the next hit-points
      // visit, what the old drain carried kept. It keeps its state, position, lane and level.
      getHitPoints()
          .setDecayStep(HitPoints.decayStep(getHitPoints().getMaximum(), next.lifeTimeMs()));
      detach(MOVEMENT_SLOT);
      targeting.setMovementComponentActive(false);
      getView().setMovementComponent(false);
      getView().setMovementActive(false);
      // Everything that asks whether it is a building reads the new row from here on.
      getView().setBuilding(true);
      getView().setOccludes(true);
    }
    // The targeting component hears of the swap first, when it is switched on: its reference is
    // cleared as it stands. A component that is off hears of nothing, so the reference survives
    // the swap, a target the row resets included (none was read above, so none is stored again).
    if (targetingOn) {
      targeting.setReference(null);
      targeting.setKeptByPendingDamageCheck(false);
    }
    TargetingConfig swapped = targetingConfig(next);
    targeting.setConfig(swapped);
    // What the unit's attackers read of it, its lifetime among them, is the new row's from here on.
    getTargetView().setConfig(swapped);
    getView().setCollisionRadius(next.collisionRadius());
    getView().setMass(next.mass());
    // The occlusion query reads the row the unit has now.
    getView().setOccluder(next.occluder());
    // The slot that followed the unit hears of the swap once the row is the new one.
    if (slot != null) {
      slot.dataChanged(this);
    }
    // The movement visits read the charge range and the river jump of the row the unit has now.
    MovementConfig movementConfig =
        unit.movementConfig()
            .withCharge(next.chargeRange())
            .withJump(next.jumpEnabled(), next.jumpHeight());
    setter.setMovementConfig(movementConfig);
    unit =
        new GridUnitState(
            unit.entity(),
            unit.movement(),
            unit.targeting(),
            unit.timers(),
            movementConfig,
            // The speed budget reads every speed column of the row the unit has now on each visit:
            // a grounded evolved Royal Hog jumps the river at its new row's jump speed.
            speedConfig(next),
            StateVisitConfig.forGroundUnit(next.deployTimeMs()),
            unit.selection(),
            unit.view());
    if (target != null) {
      SelectionChain selection = unit.selection();
      TargetView kept =
          !resetTarget && selection.validate(target, ReferenceValidator.MODE_RECHECK)
              ? target
              : null;
      ReferenceSetter.setReference(
          targeting, kept, false, false, false, selection, selection.getOutcome());
    }
  }

  /**
   * Taunts the character onto an object, as a taunt's perform does: the run, armed at once, which
   * the holder lists. The perform is told to the observers first. A building that is not a crown
   * tower, as a Cannon, takes the same run as a crown tower past the arming's crown tower branch:
   * the reach tested and the reference forced again on each step, as for every building owner.
   *
   * <p>A unit that carries riders, as a Goblin Giant, has each of its riders taunted onto the same
   * object as well, in the order they were made, each by a run of its own armed after the carrier's
   * and listed by the rider's holder; the perform is told once, for the carrier. A rider's run,
   * whether it came that way or the rider was taunted itself, takes the reach test of a building
   * owner (see {@link TauntRun}).
   *
   * <p>An object to force onto that flies is taunted onto as any other; the arming judges it by the
   * ground rule while FORCE_IS_AIR holds it in the air (see {@link TauntRun#arm}).
   *
   * <p>A unit routing across underground, as a Mighty Miner switching lanes, is taunted as any
   * unit: the arming reads no pathfinding state, and the run's next step lets it go at once (see
   * {@link TauntRun#update}). The hero Knight's taunting area passes underground units by, so this
   * happens only when its hit reaches a Mighty Miner still casting on the step its lane switch
   * fires: the hit's taunt is queued and runs after the switch, later in the same step.
   *
   * <p>Refused rather than guessed: a unit tunnelling to its placement or routing across visible,
   * or a rider in a pathfinding state, which no recording holds; a rider that already lists a run
   * of the same row; and an object to force onto that is not in the battle.
   */
  @Override
  public ActionInstance taunt(Taunt action, ActionOwner instigator, ActionOwner forced, int phase) {
    String refused = null;
    if (tunnelling() || ingamePathfinding() && getData().ingamePathfindVisible()) {
      refused = "a unit tunnelling to its placement or routing across visible, which";
    } else if (riders().stream().anyMatch(CharacterEntity::pathfinding)) {
      refused = "a unit with a rider in a pathfinding state, which";
    } else if (riders().stream().anyMatch(rider -> rider.listsRunOf(action))) {
      refused = "a rider that lists a run of it already, which";
    } else if (!(forced instanceof WorldEntity)) {
      refused = "an object not in the battle, which";
    }
    if (refused != null) {
      throw new UnsupportedOperationException(
          action.name() + " taunts " + name() + " onto " + refused + " is not modelled");
    }
    WorldEntity onto = (WorldEntity) forced;
    world.getEvents().tauntPerformed(this, action.name(), phase, instigator, onto);
    TauntRun run = new TauntRun(action, this, onto);
    run.start();
    // The carrier's riders are taunted onto the same object, each by its own run, after the
    // carrier's run is armed.
    for (CharacterEntity rider : List.copyOf(riders())) {
      TauntRun ridden = new TauntRun(action, rider, onto);
      ridden.start();
      rider.actionHolder().list(ridden);
    }
    return run;
  }

  /** Whether the unit is in a pathfinding state, which a taunt on its carrier does not model. */
  private boolean pathfinding() {
    int state = getView().getState();
    return state == GridEntityState.SPAWN_PATHFIND || state == GridEntityState.INGAME_PATHFIND;
  }

  /** Whether the unit's holder lists an unfinished run of the action's row. */
  private boolean listsRunOf(Taunt action) {
    for (ActionInstance instance : actionHolder().running()) {
      if (!instance.isFinished() && instance.getAction().name().equals(action.name())) {
        return true;
      }
    }
    return false;
  }

  /**
   * The champion slot of the side's king that follows the character, the first before the second;
   * null for none, a clone, or a battle without a king's slots.
   */
  ChampionController followingSlot() {
    TowerEntity king = world.kingTower(side());
    if (king == null) {
      return null;
    }
    for (int n = 1; n <= 2; n++) {
      ChampionController slot = king.championSlot(n);
      if (slot != null && slot.follows(this)) {
        return slot;
      }
    }
    return null;
  }

  /**
   * Whether a ground-to-air run on the character holds it in the air: climbing or held, it raises
   * FORCE_IS_AIR on each step and pushes the character's height itself.
   */
  private boolean liftedByRun() {
    for (ActionInstance instance : actionHolder().running()) {
      if (instance instanceof GroundToAirRun run
          && (run.phase() == GroundToAirRun.CLIMBING || run.phase() == GroundToAirRun.HELD)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Whether a ground-to-air run on the character is bringing it back down: descending, it pushes
   * the character's height itself and raises FORCE_IS_AIR while more than 149 ms are left.
   */
  private boolean landedByRun() {
    for (ActionInstance instance : actionHolder().running()) {
      if (instance instanceof GroundToAirRun run && run.phase() == GroundToAirRun.DESCENDING) {
        return true;
      }
    }
    return false;
  }

  /** Refuses a swap whose effect is not established. */
  private void refuseSwap(UnitData next) {
    UnitData current = getData();
    // A walking unit may take a building row that stands still and drains over a lifetime, as the
    // Moving Cannon breaks into its broken cannon; no other swap to a building is established.
    boolean breaksDown =
        !current.building()
            && current.speed() != 0
            && current.lifeTimeMs() == 0
            && next.building()
            && next.speed() == 0
            && next.lifeTimeMs() > 0;
    // A walking unit may take a walking row that drains over a lifetime, as the Goblin Demolisher
    // takes its kamikaze form.
    boolean startsLifetime =
        !current.building()
            && !next.building()
            && current.speed() != 0
            && next.speed() != 0
            && current.lifeTimeMs() == 0
            && next.lifeTimeMs() > 0;
    // A flying unit may take a row that flies at the same height, as the evolved Royal Hog takes
    // its grounded row as it lands: the layer and the height are read through the row on demand,
    // and the swap touches neither the movement component nor what a run pushed.
    boolean sameFlight =
        current.air() && next.air() && current.flyingHeight() == next.flyingHeight();
    // A ground unit a ground-to-air run holds in the air may take a flying row, as the hero Wizard
    // takes its flying row at the height: its layer is the run's FORCE_IS_AIR and its height the
    // run's push, which the swap leaves alone. The movement config built from the old row reads its
    // flying height only with direct paths, so a row that flies by them is refused.
    boolean liftedToFlight =
        !current.air() && next.air() && !next.flyDirectPaths() && liftedByRun();
    // And a flying row taken that way may give way to a ground row while the run brings the unit
    // back down, as the hero Wizard takes its ground row again as its descent starts: the layer is
    // the run's FORCE_IS_AIR until the run stops raising it, then the ground row's, and the height
    // the run's push; the movement config was built from a ground row.
    boolean landedFromFlight =
        current.air() && !next.air() && !current.flyDirectPaths() && landedByRun();
    // A building without a speed or a lifetime may take another such building row, as the
    // Tombstone hero's dummy takes its broken row: neither has a movement component, and the swap
    // only recomputes the hit points' maximum.
    boolean buildingToBuilding =
        current.building()
            && next.building()
            && !current.hasMovementComponent()
            && !next.hasMovementComponent()
            && current.lifeTimeMs() == 0
            && next.lifeTimeMs() == 0;
    // A ground unit without a movement component may take a ground row with a speed, as the
    // Tombstone hero's passive monster takes its active row: the swap builds it a new movement
    // component.
    boolean buildsMovement =
        !current.building()
            && !next.building()
            && !current.air()
            && !next.air()
            && !hasMovementComponent()
            && next.hasMovementComponent();
    // A unit draining over a lifetime may take a row without one, the same monster again: the hit
    // points' data hook ends the drain.
    boolean endsLifetime =
        !current.building()
            && !next.building()
            && current.lifeTimeMs() > 0
            && next.lifeTimeMs() == 0;
    // A row with an ability may give way to one without, once the unit is not casting: the battle
    // object keeps no copy of the ability, every reader asks the row it has.
    boolean dropsAbility =
        current.ability() != null
            && next.ability() == null
            && getView().getState() != GridEntityState.CASTING;
    // The deploy time is read only as the unit enters the deploying state, so it may change once
    // the unit has deployed.
    int state = getView().getState();
    boolean deployed =
        state != GridEntityState.DEPLOYING
            && state != GridEntityState.WAITING_TO_DEPLOY
            && state != GridEntityState.CLONE_SETUP;
    // Likewise a unit that jumps the river may take a row that jumps it alike.
    boolean sameJump =
        current.jumpEnabled()
            && next.jumpEnabled()
            && current.jumpHeight() == next.jumpHeight()
            && current.jumpSpeed() == next.jumpSpeed();
    // A unit may give up its charge and its river jump for a row with neither, as the hero Dark
    // Prince takes its walking row: the swap leaves the movement component as it stands, and every
    // later visit reads the new row, so a charge under way ends at the next displacement and no
    // jump starts. Refused mid-jump, and once charged outside the casting state, whose strike the
    // new row would carry.
    // A charged unit that casts gives its charge up all the same, as the hero Dark Prince does when
    // its tap waited out a river jump and the cast starts on the landing step with the charge
    // full. A casting unit does not walk, and it strikes only when the new row's ability keeps its
    // target, which is refused; its next displacement outside the walking state, or at the latest
    // its leaving the casting state, sets the charge again from the row it has then: no charge for
    // a row without a charge range.
    boolean castsWithoutStriking =
        state == GridEntityState.CASTING
            && (next.ability() == null || !next.ability().keepCurrentTarget());
    boolean chargeGivenUp =
        chargeProgress() < MovementState.CHARGE_COMPLETE || castsWithoutStriking;
    boolean dropsChargeAndJump =
        next.chargeRange() == 0
            && !next.jumpEnabled()
            && getBuffs().overrideChargeRange() == 0
            && state != GridEntityState.JUMPING
            && chargeGivenUp;
    String refused = null;
    if ((next.air() || current.air()) && !sameFlight && !liftedToFlight && !landedFromFlight
        || (current.building() || next.building()) && !breaksDown && !buildingToBuilding) {
      refused = "a building or a flying row";
    } else if (!breaksDown && !buildsMovement && (current.speed() == 0) != (next.speed() == 0)) {
      refused = "a movement component built or freed";
    } else if (!breaksDown
        && !startsLifetime
        && !endsLifetime
        && (current.lifeTimeMs() != 0 || next.lifeTimeMs() != 0)) {
      refused = "a lifetime";
    } else if (current.spawnCharacter() != null || next.spawnCharacter() != null) {
      refused = "a spawner";
    } else if (current.rarity() != next.rarity()) {
      refused = "a level packed against another rarity";
    } else if (current.deployTimeMs() != next.deployTimeMs() && !deployed) {
      refused = "another deploy time";
    } else if (!Objects.equals(current.ability(), next.ability()) && !dropsAbility) {
      refused = "another ability";
    } else if (!dropsChargeAndJump
        && (current.chargeRange() != 0
            || next.chargeRange() != 0
            || getBuffs().overrideChargeRange() != 0
            || (current.jumpEnabled() || next.jumpEnabled()) && !sameJump)) {
      refused = "a charge or a river jump";
    } else if (current.dashCooldown() != 0 || next.dashCooldown() != 0) {
      refused = "a dash";
    }
    if (refused != null) {
      throw new UnsupportedOperationException(
          name() + " taking " + next.name() + " asks for " + refused + ", which is not modelled");
    }
  }

  /** The row the character runs as it starts an attack, built on first use. */
  private BattleAction startingAttackRow;

  /** Schedules the character's starting-attack row on itself, the character as its cause. */
  private void startingAttack() {
    if (startingAttackRow == null) {
      startingAttackRow =
          world.getActions().build(getData().onStartingAttackAction(), world.binding(this));
    }
    actionHolder().schedule(startingAttackRow, ActionHolder.OWN_DELAY, false, actionHolder());
  }

  /**
   * Refuses the parts of a character's attack that are not established: an attack sequence whose
   * mode moves the index by itself other than a continuous-damage attacker's and a static loop's
   * (the Manual mode, whose index only actions move, is accepted), and an entry's variable damage
   * time outside a continuous-damage attacker, where no window is walked. An entry without a
   * projectile or an action on a unit that fires is not refused: in an order of two or more the
   * entry's projectile decides the hit, so its hit is a direct hit. An entry's action is
   * established in place of a projectile, read from an order of two or more by an index only
   * actions move, and in a sequence of one beside the row's own projectile; one with a projectile,
   * in a continuous-damage attacker's or on a charging row is refused, and in a sequence of one
   * also on a multi-target attacker or beside a buff on damage, which the hit would apply only
   * without a projectile. An entry's DamageSpecialOverride is established for a charged hit only,
   * so one on a unit that loads a special attack is refused.
   */
  private static void refuseAttack(UnitData data) {
    AttackSequence sequence = data.attackSequence();
    boolean windowed = sequence.mode() == AttackSequence.MODE_HITTIME;
    boolean looped = sequence.mode() == AttackSequence.MODE_STATIC_LOOP;
    boolean manual = sequence.mode() == AttackSequence.MODE_MANUAL;
    String refused = null;
    if (sequence.mode() != AttackSequence.MODE_NONE && !windowed && !looped && !manual) {
      refused = "an attack sequence whose mode " + sequence.mode() + " moves the index itself";
    } else if (!sequence.replacesAttack()) {
      // In a sequence of one the entry's action is still read, beside the row's own projectile.
      for (AttackSequence.Entry entry : sequence.entries()) {
        if (entry.doAttackAction() == null) {
          continue;
        }
        if (windowed || manual || data.chargeRange() != 0) {
          refused =
              "an attack sequence entry's action in a continuous-damage attacker or on a"
                  + " charging row";
        } else if (data.multipleTargets() >= 2 || data.buffOnDamage() != null) {
          refused =
              "an attack sequence entry's action in a sequence of one on a multi-target attacker"
                  + " or beside a buff on damage";
        }
      }
    } else {
      for (int index = 0; index < sequence.order().size(); index++) {
        AttackSequence.Entry entry = sequence.entryAt(index);
        boolean acts = entry.doAttackAction() != null;
        if (!windowed && entry.overridesMore()) {
          refused = "an attack sequence entry's variable damage time outside a timer-driven mode";
        } else if (acts
            && (windowed || manual || entry.projectile() != null || data.chargeRange() != 0)) {
          refused =
              "an attack sequence entry's action with a projectile, in a continuous-damage"
                  + " attacker or on a charging row";
        }
      }
    }
    if (refused == null && data.chargeRange() != 0 && data.hasProjectile()) {
      refused = "a charge on a unit that fires, whose charged shot is not established";
    }
    // An entry's DamageSpecialOverride replaces the damage of a loaded special hit too, whose
    // special damage the battle does not model; only a charged hit's is.
    if (refused == null && data.specialRange() != 0) {
      for (AttackSequence.Entry entry : sequence.entries()) {
        if (entry.damageSpecialOverride() >= 0) {
          refused =
              "an attack sequence entry's DamageSpecialOverride on a unit that loads a special"
                  + " attack, whose special hit's damage is not established";
        }
      }
    }
    if (refused != null) {
      throw new UnsupportedOperationException(data.name() + " has " + refused + ", not modelled");
    }
  }

  /** The children linked into this character's group, newest first. */
  public List<CharacterEntity> group() {
    return Collections.unmodifiableList(group);
  }

  /**
   * Links a child into this character's group right after the character, ahead of every child
   * linked before it.
   */
  @Override
  public void linkIntoGroup(SpawnHost child) {
    CharacterEntity linked = (CharacterEntity) child;
    group.add(0, linked);
    linked.groupSource = this;
    // The same link the card's construction makes: the child right after this character in its
    // chain, ahead of the one that followed it, and the child marked as in a group. This character
    // keeps its own mark, which a lone source never gets.
    linked.chained = true;
    linked.chainPrevious = this;
    linked.chainNext = chainNext;
    if (chainNext != null) {
      chainNext.chainPrevious = linked;
    }
    chainNext = linked;
    world.getEvents().groupLinked(this, linked);
  }

  /**
   * The character's group chain for the group checks: its mark, and the chain from its first unit,
   * walking back along the links, then forward to the last.
   */
  @Override
  public GroupChain groupChain() {
    List<GroupChain.Member> members = new ArrayList<>();
    if (chained) {
      CharacterEntity head = this;
      while (head.chainPrevious != null) {
        head = head.chainPrevious;
      }
      for (CharacterEntity member = head; member != null; member = member.chainNext) {
        CharacterEntity built = member;
        members.add(
            new GroupChain.Member(
                new EntityFilterSubject(member),
                member.actionHolder(),
                member == this,
                row -> world.getActions().build(row, world.binding(built))));
      }
    }
    return new GroupChain(chained, members, side() & 1, getData().name());
  }

  /**
   * Links the character into its card's group chain after the unit the card made before it, as the
   * card's construction does right after making it.
   *
   * @param previous the unit made before it, or null for the first
   */
  void linkAfter(CharacterEntity previous) {
    chained = true;
    chainPrevious = previous;
    chainNext = null;
    if (previous != null) {
      previous.chainNext = this;
    }
    world.getEvents().chainLinked(this, previous);
  }

  /**
   * The first unit of the character's card group chain, walking back from it; null for a character
   * in no chain.
   */
  CharacterEntity chainHead() {
    if (!chained) {
      return null;
    }
    CharacterEntity head = this;
    while (head.chainPrevious != null) {
      head = head.chainPrevious;
    }
    return head;
  }

  /** Whether the character carries the group mark: it is in a card's or a spawn's group chain. */
  boolean inChain() {
    return chained;
  }

  /**
   * How many units the character's chain holds, from its first unit, walking back along the links,
   * to its last.
   */
  int chainSize() {
    CharacterEntity head = this;
    while (head.chainPrevious != null) {
      head = head.chainPrevious;
    }
    int size = 0;
    for (CharacterEntity member = head; member != null; member = member.chainNext) {
      size++;
    }
    return size;
  }

  /**
   * Links a child the character's spawner made into its chain right after it, ahead of the unit
   * that followed it, and marks the child as in a group. Unlike a spawn row's group link, nothing
   * else is recorded.
   *
   * @param child the child just made
   */
  void linkSpawnIntoChain(CharacterEntity child) {
    child.chained = true;
    child.chainPrevious = this;
    child.chainNext = chainNext;
    if (chainNext != null) {
      chainNext.chainPrevious = child;
    }
    chainNext = child;
    world.getEvents().chainLinked(child, this);
  }

  /**
   * The leave reset of a character the fold lets go of instead of admitting, as a buff's child
   * whose carrier left before it: it leaves the card group chain it was linked into, joining the
   * units on either side of it, and nothing else hears of it.
   */
  @Override
  protected void releasedAtFold() {
    super.releasedAtFold();
    if (leaveChain()) {
      world.getEvents().chainUnlinked(this);
    }
  }

  /** The unit after the character in its card group chain, or null for none. */
  CharacterEntity chainNext() {
    return chainNext;
  }

  /**
   * Takes the character out of its card group chain as it is released, joining the units on either
   * side of it.
   *
   * @return true when it was in a chain
   */
  boolean leaveChain() {
    // A lone source a child was linked after holds links without a group mark of its own.
    if (!chained && chainPrevious == null && chainNext == null) {
      return false;
    }
    if (chainPrevious != null) {
      chainPrevious.chainNext = chainNext;
    }
    if (chainNext != null) {
      chainNext.chainPrevious = chainPrevious;
    }
    chainPrevious = null;
    chainNext = null;
    chained = false;
    return true;
  }

  /**
   * Unlinks the character from the group it was linked into, as it is released.
   *
   * @return the character whose group it left, or null when it was in none
   */
  CharacterEntity leaveGroup() {
    CharacterEntity source = groupSource;
    if (source != null) {
      source.group.remove(this);
      groupSource = null;
    }
    return source;
  }

  /**
   * The character's view at placement: deploying, facing up the arena from the bottom side and down
   * it from the top side, in the lane of the road nearest to the deploy position; a building has no
   * movement component and occludes the cells it stands on.
   */
  private static GridEntity createView(
      TileMap tileMap, UnitData data, String name, int side, int x, int y) {
    GridEntity view = new GridEntity();
    view.setName(name);
    view.setSide(side);
    view.setCollisionRadius(data.collisionRadius());
    view.setMass(data.mass());
    // An air unit is created at its row's flying height and keeps it; the layer tests of the
    // contact passes compare that height, the validator the air answer.
    view.setAir(data.air());
    view.setZ(data.flyingHeight());
    // A building has no movement component, and stands in the overlay as an obstacle; an
    // occluder stands in it too while it stands still. A row without a speed has no movement
    // component either, a building or not.
    view.setBuilding(data.building());
    view.setOccludes(data.building());
    view.setOccluder(data.occluder());
    view.setMovementComponent(data.hasMovementComponent());
    view.setMovementActive(data.hasMovementComponent());
    view.setTargetable(1);
    view.setX(x);
    view.setY(y);
    view.setLane(LaneAssignment.lane(tileMap, x, y, -1, 0));
    view.setState(GridEntityState.DEPLOYING);
    view.setDeployCountdown(data.deployTimeMs());
    view.setDirX(0);
    view.setDirY(
        side == SIDE_BOTTOM ? MovementState.DIRECTION_SCALE : -MovementState.DIRECTION_SCALE);
    return view;
  }

  /**
   * Asks the unit's setter for a state, as a hooking projectile does of its target and its owner.
   *
   * @param state the state asked for
   */
  void requestState(int state) {
    setter.setState(getView(), state);
  }

  /**
   * Has the unit follow a hooking projectile: its state visit puts it where the projectile is each
   * tick while it is pulled, and a hook on a building drags it while it follows.
   *
   * @param projectile the hooking projectile
   */
  void follow(ProjectileEntity projectile) {
    unit.timers().setFollowTarget(projectile);
  }

  /**
   * The character's notice of a removal: the components hear first; then a projectile it followed
   * is forgotten and, outside a clone's setup, the unit is resumed. The resume does nothing in a
   * pulled state, whose next state visit, finding nothing to follow, asks for standing; an owner a
   * hook dragged to a building has moved on already, and stays moving.
   */
  @Override
  protected void entityRemoved(BattleEntity removed) {
    super.entityRemoved(removed);
    if (removed instanceof ProjectileEntity projectile
        && unit.timers().getFollowTarget() == projectile) {
      unit.timers().setFollowTarget(null);
      world.getEvents().followLeft(this, projectile);
      if (getView().getState() != GridEntityState.CLONE_SETUP) {
        ResumeHelper.resume(
            getView(), unit.stateConfig(), stateQueries(), new ArrayList<>(), setter);
      }
    }
  }

  /** Tells the battle of a special load the visit armed, with the ring its reference stood in. */
  private void specialArmed() {
    TargetView reference = unit.targeting().getReference();
    long dx = reference.x() - getView().getX();
    long dy = reference.y() - getView().getY();
    UnitData data = getData();
    world
        .getEvents()
        .specialArmed(
            this,
            world.entityOf(reference.getEntity()),
            dx * dx + dy * dy,
            reference.radius() + data.specialMinRange(),
            reference.radius() + data.specialRange(),
            data.specialLoadTimeMs(),
            unit.targeting().getSpecialLoadTimerMs());
  }

  /**
   * The targeting component's reset as it is switched off: a unit whose dashes chain ends its
   * chain, and every unit has its strike-now byte cleared. The charge itself is the movement
   * component's and stays as it is, so a charge the switch-off leaves complete, as a jump that a
   * stun reaches leaves it, strikes no charged hit at once when the component is on again: the byte
   * is set anew only by a charged step in the moving state, and a unit that stops to attack before
   * one loses the charge at its standing step.
   */
  @Override
  protected void targetingSwitchedOff() {
    if (getData().dashCount() >= 1) {
      dashReset();
    }
    unit.targeting().setChargeStrike(false);
  }

  /** Switches a component on or off, the movement component's view and targeting bits with it. */
  void switchComponent(int slot, boolean on) {
    setActive(slot, on);
    if (slot == TARGETING_SLOT && !on) {
      targetingSwitchedOff();
    }
    if (slot == MOVEMENT_SLOT && getView().isMovementComponent()) {
      getView().setMovementActive(on);
      unit.targeting().setMovementComponentActive(on);
    }
  }

  /** What a hook's states do on the unit beyond its setter's fields. */
  private final class HookStates implements GridStateSetter.Following {

    @Override
    public void components(boolean on) {
      switchComponent(MOVEMENT_SLOT, on);
      switchComponent(TARGETING_SLOT, on);
    }

    @Override
    public void movementOn() {
      switchComponent(MOVEMENT_SLOT, true);
    }

    @Override
    public boolean targetingOn() {
      return isActive(TARGETING_SLOT);
    }

    /** The raw clear of a reference the range test no longer passes: no setter, no resume. */
    @Override
    public void dropReferenceOutOfRange() {
      TargetingState t = unit.targeting();
      TargetView reference = t.getReference();
      if (reference != null && !RangeTest.referenceInRange(t, reference, 0)) {
        t.setReference(null);
        t.setKeptByPendingDamageCheck(false);
      }
    }

    /**
     * A unit let go on a cell it may not stand on is moved to the nearest cell off the water. While
     * it still follows a projectile on a side that has an owner, the owner's y is the reference
     * that narrows the rows searched; otherwise any row. A pulled target no longer follows the hook
     * by then, as the hook is gone; an owner the hook dragged to a building still follows it as it
     * is let go, and the owner is the unit itself.
     */
    @Override
    public void standOrRelocate() {
      GridEntity view = getView();
      CellGrid grid = world.getGrid();
      if (CellTests.cellBlocked(grid, view.getX(), view.getY()) == 0) {
        return;
      }
      int reference = -1;
      if (unit.timers().getFollowTarget() instanceof ProjectileEntity followed
          && followed.getSide() != SpatialIndex.NEUTRAL_SIDE
          && followed.getOwner() != null) {
        reference = followed.getOwner().getView().getY();
      }
      int packed =
          Relocation.relocate(
              grid.getWidth(), grid.getHeight(), view.getX(), view.getY(), reference, grid::water);
      world
          .getEvents()
          .relocated(
              CharacterEntity.this,
              view.getX(),
              view.getY(),
              Relocation.unpackX(packed),
              Relocation.unpackY(packed));
      view.setX(Relocation.unpackX(packed));
      view.setY(Relocation.unpackY(packed));
    }

    @Override
    public void tailGate() {
      stateTailGate();
    }
  }

  /**
   * The speed columns of a row, as the speed budget reads them: the walking speed, the charge
   * multiplier, the jump speed (jumping and dashing), the spawn-pathfinding speed and the in-game
   * pathfinding columns. Built for the row the unit is made with and again for each row it swaps
   * to, since the budget reads the row the unit has now on every visit.
   */
  private static SpeedConfig speedConfig(UnitData data) {
    return SpeedConfig.forGroundUnit(data.speed())
        .withChargeMultiplier(data.chargeSpeedMultiplier())
        .withJumpSpeed(data.jumpSpeed())
        .withSpawnPathfindSpeed(data.spawnPathfindSpeed())
        .withIngamePathfind(data.ingamePathfindSpeed(), data.ingamePathfindVisible());
  }

  private static TargetingConfig targetingConfig(UnitData data) {
    return TargetingConfig.forUnit(
            data.range(),
            data.sightRange(),
            data.collisionRadius(),
            data.hitSpeedMs(),
            data.loadTimeMs(),
            data.attacksGround(),
            data.attacksAir())
        .toBuilder()
        .configKey(data.name())
        .isBuilding(data.building())
        .targetOnlyBuildings(data.targetOnlyBuildings())
        .multipleTargets(data.multipleTargets())
        .uniqueMultipleTargets(data.uniqueMultipleTargets())
        .rememberMultipleTargets(data.rememberMultipleTargets())
        .allTargetsHit(data.allTargetsHit())
        .attackSequenceMode(data.attackSequence().mode())
        .attackSequenceLength(data.attackSequence().order().size())
        // The range helpers read the entry the index selects: its attack range and minimum range
        // replace the row's at any length of the order.
        .attackSequenceStepIds(data.attackSequence().order())
        .attackSequenceEntries(data.attackSequence().targetingEntries())
        .hasOnStartingAttackAction(data.onStartingAttackAction() != null)
        .crownTowerDamagePercent(data.crownTowerDamagePercent())
        .hasProjectile(data.hasProjectile())
        .hasSpecialProjectile(data.projectileSpecial() != null)
        .areaDamageRadius(data.areaDamageRadius())
        .selfAsAoeCenter(data.selfAsAoeCenter())
        .overrideAttackFinishTime(data.overrideAttackFinishTime())
        .attackFinishTime(data.attackFinishTimeMs())
        .resetHitTimerWhenNoTarget(data.resetHitTimerWhenNoTarget())
        .minimumRange(data.minimumRange())
        .sightClip(data.sightClip())
        .sightClipSide(data.sightClipSide())
        .loadFirstHit(data.loadFirstHit())
        .keepChargingAfterAttack(data.keepChargingAfterAttack())
        .jumpHeight(data.jumpHeight())
        .dashCooldown(data.dashCooldown())
        .dashMinRange(data.dashMinRange())
        .dashMaxRange(data.dashMaxRange())
        .dashLandingTime(data.dashLandingTimeMs())
        .dashStopsAtContact(data.dashToTargetRadius())
        .dashCount(data.dashCount())
        .dashImmuneToDamageTime(data.dashImmuneToDamageTimeMs())
        .targetOnlyTroops(data.targetOnlyTroops())
        .ignoreTargetsWithBuff(data.ignoreTargetsWithBuff() != null)
        .deprioritizeTargetsWithBuff(data.deprioritizeTargetsWithBuff())
        .keepTargetWithPendingDamage(data.keepTargetWithPendingDamage())
        .lifeTime(data.lifeTimeMs())
        .specialRange(data.specialRange())
        .specialMinRange(data.specialMinRange())
        .specialLoadTime(data.specialLoadTimeMs())
        .specialIgnoreBuildings(data.specialIgnoreBuildings())
        .build();
  }

  private boolean deploying() {
    return getView().getState() == GridEntityState.DEPLOYING;
  }

  /**
   * A character's death switches its movement component off, so the rest of the tick skips its
   * movement visit and an area effect's pull passes it over. Its targeting component stays on, so a
   * hit it has due in the same tick still lands; the standard game switches that off too only under
   * a global setting it leaves off. The death slot does this after the buffs have ended: a goblin a
   * Goblin Curse leaves, visited as it is made, still sees the dying character moving, and takes
   * the side its avoidance blend steers by.
   */
  @Override
  protected void deathSwitches() {
    if (getView().isMovementComponent()) {
      switchComponent(MOVEMENT_SLOT, false);
    } else {
      getView().setMovementActive(false);
    }
  }

  /**
   * After each projectile it launches, a unit whose row pushes it back asks for that pushback, away
   * from the projectile's aim: with the gates lifted, so even a unit whose row ignores pushback
   * recoils, as an attack's pushback, the whole distance whatever the separation, and refused only
   * while a pushback is still in flight. The pushback visit then flies it from the movement pass.
   */
  @Override
  public void launched(int aimX, int aimY) {
    recoil(aimX, aimY);
  }

  /**
   * The unit's recoil by its row's attack pushback, away from a point: after each projectile it
   * launches, away from the projectile's aim, and after a direct hit, away from where its reference
   * stood. The same request either way: the gates lifted, as an attack's pushback, the whole
   * distance, and refused while a pushback is still in flight. A row without an attack pushback
   * does not recoil.
   *
   * @param aimX the point it recoils from, along the width
   * @param aimY the point it recoils from, along the length
   */
  void recoil(int aimX, int aimY) {
    int distance = getData().attackPushBack();
    if (distance < 1) {
      return;
    }
    MovementState movement = unit.movement();
    int ran =
        PushbackRequest.request(
            movement,
            getView(),
            pushbackQueries,
            aimX,
            aimY,
            distance,
            true,
            true,
            false,
            false,
            false);
    world
        .getEvents()
        .pushbackRequested(
            this, ran == 1 && movement.getPushbackInFlight() == 1, aimX, aimY, movement);
  }

  /**
   * An area's push on the character, after the area's damage: a character that stands without a
   * movement component, whose row or one of whose buffs ignores pushback or that the damage killed
   * is left where it is. Otherwise its movement component is switched on and a pushback is asked
   * for, away from the point, with every gate in place and nothing lifted.
   *
   * <p>The switch is the whole component's, as {@link #switchComponent} makes it: the slot, the
   * view's flag and the targeting's bit together. For a unit a hook holds with its movement off
   * (pulled, or the hook's owner) this lets the pushback fly from the next movement visit on while
   * the hold lasts.
   *
   * <p>This is the push of a circle-shaped area effect's hits; an area's damage asks {@link
   * #pushedByAreaDamage} instead, which tests more before the switch.
   *
   * @param x the point it is pushed away from, along the width
   * @param y the point it is pushed away from, along the length
   * @param distance how far
   * @return true when the pushback was asked for
   */
  boolean pushedByArea(int x, int y, int distance) {
    return pushedByArea(x, y, distance, false);
  }

  /**
   * The push of an area's damage on the character, after its damage: a projectile's impact, a
   * death, a landing or a dash's area, an area effect's damage. As {@link #pushedByArea(int, int,
   * int)}, but before its movement is switched on the area damage also leaves where it is a
   * character whose pushback is already in flight, a hidden one, and one a hook on a building drags
   * (a Fisherman in FOLLOWING_REMOVED_BUILDING): its movement stays as it was, and nothing is
   * asked.
   *
   * <p>Each of the three would have its request refused anyway; the test before the switch keeps a
   * held unit's movement off. A Fisherman pushed just before his hook lands keeps that pushback in
   * flight, frozen with his movement, while the hook drags him to a building or holds him as it
   * pulls a troop: a second area on him leaves it frozen until the hook lets go, where a switch
   * would let it fly on at once.
   *
   * @param x the point it is pushed away from, along the width
   * @param y the point it is pushed away from, along the length
   * @param distance how far
   * @return true when the pushback was asked for
   */
  boolean pushedByAreaDamage(int x, int y, int distance) {
    return pushedByArea(x, y, distance, true);
  }

  /**
   * The area push of {@link #pushedByArea(int, int, int)}, with the area damage's own gate before
   * the switch when asked.
   */
  private boolean pushedByArea(int x, int y, int distance, boolean areaDamage) {
    if (!getView().isMovementComponent()
        || getData().ignorePushback()
        || getBuffs().ignoresPushBack()
        || !HitPoints.alive(getHitPoints())) {
      return false;
    }
    // The area damage's gate, asked before the switch: a pushback in flight, hidden, or dragged to
    // a building by its own hook. None of them is lifted by an area's damage.
    if (areaDamage
        && (unit.movement().getPushbackInFlight() != 0
            || hidden()
            || getView().getState() == GridEntityState.FOLLOWING_REMOVED_BUILDING)) {
      return false;
    }
    switchComponent(MOVEMENT_SLOT, true);
    MovementState movement = unit.movement();
    int ran =
        PushbackRequest.request(
            movement,
            getView(),
            pushbackQueries,
            x,
            y,
            distance,
            false,
            false,
            false,
            false,
            false);
    world
        .getEvents()
        .pushbackRequested(this, ran == 1 && movement.getPushbackInFlight() == 1, x, y, movement);
    return true;
  }

  /** Whether the character's movement component is on, which a push request asks first. */
  boolean movementOn() {
    return hasMovementComponent() && isActive(MOVEMENT_SLOT);
  }

  /**
   * A push request away from a point, as the evolved Executioner's strong hit asks it: every gate
   * in place and nothing lifted, the whole distance, refused while a pushback is in flight. Its
   * movement is not switched on: each caller asks first that it is on.
   *
   * @param x the point it is pushed away from, along the width
   * @param y the point it is pushed away from, along the length
   * @param distance how far
   */
  void pushedFrom(int x, int y, int distance) {
    MovementState movement = unit.movement();
    int ran =
        PushbackRequest.request(
            movement,
            getView(),
            pushbackQueries,
            x,
            y,
            distance,
            false,
            false,
            false,
            false,
            false);
    world
        .getEvents()
        .pushbackRequested(this, ran == 1 && movement.getPushbackInFlight() == 1, x, y, movement);
  }

  /**
   * A push request away from a point, as the filter form of an area effect asks it with its push
   * columns: the gates lifted when asked, the separation taken off when asked, and accepted with a
   * pushback in flight, keeping the longer one, when asked; never as the character's own attack and
   * never while it is hidden. Its movement is not switched on: the caller asks first that it is on.
   *
   * @param x the point it is pushed away from, along the width
   * @param y the point it is pushed away from, along the length
   * @param distance how far
   * @param liftGates true to push it whatever its row, buffs, flags or being dragged say
   * @param subtract true to take the current separation off the distance first
   * @param keepLonger true to accept it with a pushback in flight, keeping the longer one
   */
  void pushedByArea(
      int x, int y, int distance, boolean liftGates, boolean subtract, boolean keepLonger) {
    MovementState movement = unit.movement();
    int ran =
        PushbackRequest.request(
            movement,
            getView(),
            pushbackQueries,
            x,
            y,
            distance,
            liftGates,
            false,
            subtract,
            keepLonger,
            false);
    world
        .getEvents()
        .pushbackRequested(this, ran == 1 && movement.getPushbackInFlight() == 1, x, y, movement);
  }

  /**
   * The push of an attack sequence step's direct hit on the character, away from where the attacker
   * stands: the whole distance, not counted as the character's own attack, refused while a pushback
   * is in flight or the character is hidden, and refused by its row, its buffs, its no-pushback
   * flag or its being dragged unless the step lifts those gates. Its movement is not switched on.
   *
   * @param x the attacker's position along the width
   * @param y the attacker's position along the length
   * @param distance how far
   * @param liftGates true when the step's push lifts the gates (IsMeleePushbackAll)
   */
  void pushedByStep(int x, int y, int distance, boolean liftGates) {
    MovementState movement = unit.movement();
    int ran =
        PushbackRequest.request(
            movement,
            getView(),
            pushbackQueries,
            x,
            y,
            distance,
            liftGates,
            false,
            false,
            false,
            false);
    world
        .getEvents()
        .pushbackRequested(this, ran == 1 && movement.getPushbackInFlight() == 1, x, y, movement);
  }

  /**
   * The push of a unit entering the deploying state near the character: a pushback away from the
   * unit with the gates lifted, so even a row that ignores pushback is pushed, refused only while a
   * pushback is in flight or the character is hidden. Its movement is not switched on: only one
   * whose movement is on is asked.
   *
   * @param x the unit's position along the width
   * @param y the unit's position along the length
   * @param distance how far
   */
  void pushedOnDeploy(int x, int y, int distance) {
    MovementState movement = unit.movement();
    int ran =
        PushbackRequest.request(
            movement, getView(), pushbackQueries, x, y, distance, true, false, false, false, false);
    world
        .getEvents()
        .pushbackRequested(this, ran == 1 && movement.getPushbackInFlight() == 1, x, y, movement);
  }

  /**
   * A push from a hit along a projectile's way: only a character whose movement is on and that is
   * not waiting to deploy is pushed, away from the projectile, with the gates that would refuse it
   * lifted when the projectile's row pushes all.
   *
   * @param x the projectile's position along the width
   * @param y the projectile's position along the length
   * @param distance how far
   * @param liftGates true when the row pushes all
   */
  void pushedByTravellingHit(int x, int y, int distance, boolean liftGates) {
    if (!getView().isMovementComponent() || !getView().isMovementActive() || waiting()) {
      return;
    }
    MovementState movement = unit.movement();
    int ran =
        PushbackRequest.request(
            movement,
            getView(),
            pushbackQueries,
            x,
            y,
            distance,
            liftGates,
            false,
            false,
            false,
            false);
    world
        .getEvents()
        .pushbackRequested(this, ran == 1 && movement.getPushbackInFlight() == 1, x, y, movement);
  }

  /**
   * A guard's push, or a carried push's: asked only of a character whose movement component is on
   * and that is not waiting to deploy; refused while a pushback is in flight unless the longer one
   * is to be kept; otherwise the pushback setter itself, every gate the request has skipped, so
   * neither the row's ignoring of pushback nor a flag or state stops it.
   *
   * @param x the point it is pushed away from, along the width
   * @param y the point it is pushed away from, along the length
   * @param distance how far
   * @param subtract true to take the current separation off the distance first
   * @param keepLonger true to accept the push with a pushback in flight, keeping the longer one
   * @return -1 when the character is not asked, else 1 when the setter ran and 0 when it was
   *     refused
   */
  int pushedByGuard(int x, int y, int distance, boolean subtract, boolean keepLonger) {
    if (!getView().isMovementComponent() || !isActive(MOVEMENT_SLOT) || waiting()) {
      return -1;
    }
    return pushEntry(x, y, distance, false, subtract, keepLonger);
  }

  /**
   * The pushback entry: refused while a pushback is in flight unless the longer one is to be kept;
   * otherwise the pushback setter itself, every gate the request has skipped, so neither the row's
   * ignoring of pushback nor a flag or state stops it.
   *
   * @param x the point it is pushed away from, along the width
   * @param y the point it is pushed away from, along the length
   * @param distance how far
   * @param attack true when the push counts as an attack's
   * @param subtract true to take the current separation off the distance first
   * @param keepLonger true to accept the push with a pushback in flight, keeping the longer one
   * @return 1 when the setter ran and 0 when it was refused
   */
  int pushEntry(int x, int y, int distance, boolean attack, boolean subtract, boolean keepLonger) {
    MovementState movement = unit.movement();
    if (movement.getPushbackInFlight() != 0 && !keepLonger) {
      return 0;
    }
    PushbackRequest.set(
        movement, getView(), pushbackQueries, x, y, distance, attack, subtract, keepLonger);
    world.getEvents().pushbackRequested(this, movement.getPushbackInFlight() == 1, x, y, movement);
    return 1;
  }

  /**
   * Whether the targeting component is on and holds a reference, whether or not that reference is
   * still in the battle: whether the unit has a current target an action could launch at.
   */
  boolean referenceHeld() {
    return isActive(TARGETING_SLOT) && unit.targeting().getReference() != null;
  }

  /** The object the targeting component has as its target while the component is on, or null. */
  WorldEntity currentTarget() {
    if (!isActive(TARGETING_SLOT)) {
      return null;
    }
    TargetView reference = unit.targeting().getReference();
    return reference == null ? null : world.entityOf(reference.getEntity());
  }

  /**
   * The targeting queue: the ids marked since the last pre-hook, each with the highest priority it
   * was marked at, in the order first marked.
   */
  private final List<int[]> targetQueue = new ArrayList<>();

  /**
   * Marks an object in the targeting queue, as an uppercut (priority 0) and a unit's taunt step
   * (priority 1) do with the battle's target queueing on: an id already marked keeps the higher of
   * its priorities.
   *
   * @param target the object
   * @param priority its priority
   */
  void markTarget(WorldEntity target, int priority) {
    world.getEvents().uppercutMarked(this, target, priority);
    for (int[] entry : targetQueue) {
      if (entry[0] == target.getId()) {
        entry[1] = Math.max(entry[1], priority);
        return;
      }
    }
    targetQueue.add(new int[] {target.getId(), priority});
  }

  /** A character's jump samples are its movement component's, while it has one. */
  @Override
  MovementState heightSamples() {
    return unit != null && hasMovementComponent() ? unit.movement() : null;
  }

  /**
   * The pre-hook, with the targeting queue's flush at its tail while the targeting component is on:
   * the last entry with a priority of 1 or more whose object is still listed becomes the reference,
   * set without the setter's re-check, and the next targeting visit skips its candidate selection;
   * then the queue is emptied. A listed object that is not a battle entity, which only a taunt's
   * forced object or an uppercut's target is marked as, is refused.
   */
  @Override
  protected void preHook() {
    super.preHook();
    if (targetQueue.isEmpty() || !isActive(TARGETING_SLOT)) {
      return;
    }
    BattleEntity taken = null;
    for (int[] entry : targetQueue) {
      if (entry[1] >= 1) {
        BattleEntity listed = world.liveObject(entry[0]);
        if (listed != null) {
          taken = listed;
        }
      }
    }
    targetQueue.clear();
    if (taken != null) {
      if (!(taken instanceof WorldEntity onto)) {
        throw new UnsupportedOperationException(
            name() + " takes " + taken + " from its targeting queue, which is not modelled");
      }
      tauntReference(onto, true);
      unit.targeting().setSkipSelectionNextVisit(true);
    }
    world.getEvents().targetQueueFlushed(this);
  }

  /**
   * Starts the evolved Mega Knight's uppercut on the character. A clone and a rider are refused,
   * which no recording holds; a carrier is uppercut as any unit, its riders going along with it
   * (see {@link #knockback}).
   */
  @Override
  public ActionInstance uppercut(MegaKnightUppercut action, int phase, ActionOwner instigator) {
    refuseCloneOrRider(action.name());
    return new UppercutRun(action, this, phase, instigator(instigator));
  }

  /**
   * Knocks the character into the air. A rider is refused.
   *
   * <p>A clone is knocked as any unit: neither the knock's start, its put-down of a unit in a jump
   * or a dash nor its update asks whether the unit is a clone, so a clone goes up, along and down
   * as the unit it stands for would, at its 1 hit point.
   *
   * <p>A carrier is knocked as any unit: neither the knock's start nor its update asks whether the
   * unit carries riders, and the riders, which never move on their own, are put back on their ring
   * around the carrier on each movement visit, so they go up, along and down with it and keep
   * attacking from there. Nothing is started on them. A rider knocked alone, whose movement visit
   * puts it back beside its carrier, is held by no recording and stays refused.
   *
   * <p>A unit with an ability is knocked as any other: the run postpones the ability while it is
   * listed, which the ability gate alone reads, so a request in the air is left pending and cast
   * once the run has left. A unit knocked while it casts its ability or holds its follow-up state
   * carries on with it: the postponing reaches only the gate, which a cast already begun does not
   * ask again, and the knock neither reads nor changes the state, so the cast's countdowns, its
   * activation and the follow-up go on in the air as on the ground. A lane switch that activation
   * makes ends the knock on its next update; a knock started on a unit already switching lanes is
   * refused.
   */
  @Override
  public ActionInstance knockback(Knockback action, int phase, ActionOwner instigator) {
    refuseRider(action.name());
    return new KnockbackRun(action, this, phase, instigator(instigator));
  }

  /**
   * Makes an arc pull's run on the character, whose start comes once the holder has listed it. A
   * carrier is pulled as any unit, its riders put back around it on each movement visit. A pull
   * with no cause, or whose cause is not in the battle, is refused, which no row reaches; so is a
   * rider, whose pull no reference holds.
   */
  @Override
  public ActionInstance arcPull(
      ArcPullToPosition action, ActionHolder instigator, ActionContext context) {
    ActionOwner owner = instigator == null ? null : instigator.getOwner();
    ActionBinding causeBinding;
    BattleEntity cause;
    if (owner instanceof AreaEffectEntity area) {
      cause = area;
      causeBinding = area.binding();
    } else if (owner instanceof WorldEntity entity) {
      cause = entity;
      causeBinding = world.binding(entity);
    } else {
      cause = null;
      causeBinding = null;
    }
    if (cause == null || world.liveObject(cause.getId()) != cause) {
      throw new UnsupportedOperationException(
          action.name() + " pulls " + name() + " with no cause in the battle, not modelled");
    }
    if (parent != null) {
      throw new UnsupportedOperationException(
          action.name() + " pulls " + name() + ", a rider, not modelled");
    }
    return new ArcPullRun(action, this, cause, causeBinding, instigator);
  }

  /**
   * Makes an attack chain's run on the character, whose start - its first object picked and the
   * chain begun on it, or the run left waiting - comes once the holder has listed it. A clone, a
   * rider and a carrier are refused, whose chain no reference holds.
   */
  @Override
  public ActionInstance attackChain(AttackChain action, ActionHolder holder) {
    if (isClone() || parent != null || !riders().isEmpty()) {
      throw new UnsupportedOperationException(
          action.name() + " on " + name() + ", a clone, a rider or a carrier, not modelled");
    }
    // The run starts once the holder has listed it (AttackChainRun.startListed).
    return new AttackChainRun(action, this, holder);
  }

  /**
   * Starts a dashing attack chain on the character: its first object picked and the dash begun on
   * it, or the run left waiting. A clone, a rider and a carrier are refused, whose chain no
   * reference holds.
   */
  @Override
  public ActionInstance dashingAttackChain(DashingAttackChain action, ActionHolder holder) {
    if (isClone() || parent != null || !riders().isEmpty()) {
      throw new UnsupportedOperationException(
          action.name() + " on " + name() + ", a clone, a rider or a carrier, not modelled");
    }
    DashingAttackChainRun run = new DashingAttackChainRun(action, this);
    run.start();
    return run;
  }

  /** Starts the evolved Goblin Drill's relocation on the character, which must be a building. */
  @Override
  public ActionInstance goblinDrillRelocate(GoblinDrillEvoRelocate action, ActionHolder holder) {
    if (!getData().building()) {
      throw new UnsupportedOperationException(
          action.name() + " on " + name() + ", which is not a building, not modelled");
    }
    return new GoblinDrillRelocateRun(action, this, holder);
  }

  /**
   * Starts a push of the character away from what caused it. A rider is refused, as is a cause that
   * is not an object of the battle; a carrier is pushed as any unit, its riders going along with it
   * (see {@link #knockback}). A clone is pushed as any unit: neither the action, its run nor the
   * push asks whether the unit is a clone.
   */
  @Override
  public ActionInstance pushbackFromInstigator(
      DoPushbackFromInstigator action, int phase, ActionOwner instigator, int causeX) {
    refuseRider(action.name());
    WorldEntity cause = instigator(instigator);
    if (cause == null) {
      throw new UnsupportedOperationException(
          action.name() + " on " + name() + " has a cause that is not an object, not modelled");
    }
    return new PushbackFromInstigatorRun(action, this, cause, causeX);
  }

  /**
   * The push request of a push away from its cause, as the Giant hero form's slap asks it: the
   * row's switches as the request's, the whole strength, and on its success nothing more here.
   *
   * @param x the point it is pushed away from, along the width
   * @param y the point it is pushed away from, along the length
   * @param columns the push's columns
   * @return 1 when the setter ran, else 0
   */
  int pushedFromInstigator(int x, int y, DoPushbackFromInstigator.Columns columns) {
    MovementState movement = unit.movement();
    int ran =
        PushbackRequest.request(
            movement,
            getView(),
            pushbackQueries,
            x,
            y,
            columns.strength(),
            columns.forced(),
            columns.attack(),
            columns.proportional(),
            columns.resetIfStronger(),
            columns.invisible());
    world
        .getEvents()
        .pushbackRequested(this, ran == 1 && movement.getPushbackInFlight() == 1, x, y, movement);
    return ran;
  }

  /** Starts the evolved Dart Goblin's dart choice on the character. */
  @Override
  public ActionInstance blowdartDartSelect(BlowdartDartSelect action, ActionHolder instigator) {
    return new BlowdartDartSelectRun(action, this, instigator);
  }

  /** Starts a carried push's run on the character. A clone, a rider and a carrier are refused. */
  @Override
  public ActionInstance damagingPushBack(DamagingPushBack action, int phase) {
    refuseRun(action.name());
    return new DamagingPushBackRun(action, this);
  }

  /** The row the character's completed charge runs, built once; null before the first. */
  private BattleAction chargeActionRow;

  /**
   * Schedules the row's action for a completed charge on the character, the character its own
   * cause, queued as the row's own delay asks and never started at once: each time the charge
   * progress reaches complete from below. Nothing for a row without one.
   */
  private void runChargeAction() {
    String name = getData().onStartChargingAction();
    if (name == null) {
      return;
    }
    if (chargeActionRow == null) {
      chargeActionRow = world.getActions().build(name, world.binding(this));
    }
    actionHolder().schedule(chargeActionRow, ActionHolder.OWN_DELAY, false, actionHolder());
  }

  /**
   * A damage at the character's level, as its own row's rarity scales a card's damage.
   *
   * @param base the damage at the first level
   */
  int damageAtLevel(int base) {
    return LevelScaling.scale(
        ScalingGlobals.standard(),
        base,
        getPackedLevel(),
        ScalingMode.CARD_DAMAGE,
        getData().rarity());
  }

  /** Starts a barrage's run on the character. A clone, a rider and a carrier are refused. */
  @Override
  public ActionInstance cannonBarrage(CannonBarrage action, int phase) {
    refuseRun(action.name());
    return new CannonBarrageRun(action, this, phase);
  }

  /**
   * Starts a resetable area effect's run on the character. A clone, a rider and a carrier are
   * refused.
   */
  @Override
  public ActionInstance resetableAreaEffect(
      SpawnResetableAreaEffect action, int phase, ActionOwner instigator) {
    refuseRun(action.name());
    return new ResetableAreaEffectRun(action, this, phase, instigator(instigator));
  }

  /**
   * Drops a container of a balloon pop at the character's point moved by the offsets, the one along
   * the length times the team's direction, whether the character lives or has just died.
   */
  @Override
  public void dropContainer(PopBalloons action, String areaEffect, int offsetX, int offsetY) {
    int x = getView().getX() + offsetX;
    int y = AreaEffectEntity.yDirection(side()) * offsetY + getView().getY();
    world().containerAreaEffect(this, action.name(), areaEffect, x, y);
  }

  /** Refuses a run of the evolved Mega Knight's or Baby Dragon's on a clone, rider or carrier. */
  private void refuseRun(String action) {
    if (isClone() || getParent() != null || !riders().isEmpty()) {
      throw new UnsupportedOperationException(
          action + " runs on " + name() + ", a clone, a rider or a carrier, not modelled");
    }
  }

  /**
   * Refuses an uppercut on a clone or a rider, which no recording holds. A carrier takes it as any
   * unit.
   */
  private void refuseCloneOrRider(String action) {
    if (isClone() || getParent() != null) {
      throw new UnsupportedOperationException(
          action + " runs on " + name() + ", a clone or a rider, not modelled");
    }
  }

  /**
   * Refuses a knock or a push away from the cause on a rider, whose own movement visit puts it back
   * beside its carrier each step and which no recording holds. A carrier and a clone take them as
   * any unit.
   */
  private void refuseRider(String action) {
    if (getParent() != null) {
      throw new UnsupportedOperationException(
          action + " runs on " + name() + ", a rider, not modelled");
    }
  }

  /** The entity behind a cause, or null. */
  private static WorldEntity instigator(ActionOwner instigator) {
    return instigator instanceof WorldEntity entity ? entity : null;
  }

  /**
   * Puts a guard just made and registered into its deploy, as its maker does after the registration
   * visit: through the setter, then the combat gate the setter's entry ends with, which drops
   * whatever the registration visit selected and switches the targeting component off.
   */
  void deployAfterRegistration() {
    startDeploying();
    combatGate(isActive(TARGETING_SLOT) && !waiting(), setter::prepareRoute);
  }

  /**
   * Faces the character toward a point: the line to it scaled to the facing's length, whatever row
   * or column the point is on.
   */
  void faceToward(int x, int y) {
    GridEntity view = getView();
    int[] facing = {x - view.getX(), y - view.getY()};
    FixedMath.normalize(facing, MovementState.DIRECTION_SCALE);
    view.setDirX(facing[0]);
    view.setDirY(facing[1]);
  }

  /**
   * What a guard's run on the character asks of the battle: its state and deploy, the area effect
   * it makes, and its charge.
   */
  GuardHost guardHost() {
    return new GuardHost() {
      @Override
      public int state() {
        return getView().getState();
      }

      @Override
      public int deployCountdownMs() {
        return getView().getDeployCountdown();
      }

      @Override
      public void cutDeploy() {
        getView().setDeployCountdown(0);
        setter.setState(getView(), GridEntityState.STANDING);
      }

      @Override
      public int teamSign() {
        return (side() & 1) == 0 ? 1 : -1;
      }

      @Override
      public int spawnArea(String action, String row, int phase) {
        return world
            .spawnAreaEffect(CharacterEntity.this, action, row, CharacterEntity.this, 0, 0, phase)
            .getId();
      }

      @Override
      public void endArea(int id) {
        if (world.liveOrQueued(id) instanceof AreaEffectEntity areaEffect) {
          areaEffect.end();
        }
      }

      @Override
      public boolean hasTargeting() {
        // Every character has a targeting component, whether it is switched on or not.
        return true;
      }

      @Override
      public int[] clamp(int x, int y) {
        int top = world.getGrid().getWidth() * TileMap.CELL_UNITS - 1;
        int bottom = world.getGrid().getHeight() * TileMap.CELL_UNITS - 1;
        return new int[] {x > 0 ? Math.min(x, top) : 0, y > 0 ? Math.min(y, bottom) : 0};
      }

      @Override
      public void charge(int x, int y) {
        GridEntity view = getView();
        int fromX = view.getX();
        int fromY = view.getY();
        TargetView reference = unit.targeting().getReference();
        DashStart.start(
            view,
            isActive(MOVEMENT_SLOT) ? unit.movement() : null,
            unit.movementConfig(),
            x,
            y,
            0,
            0,
            world.getGrid().getWidth(),
            world.getGrid().getHeight(),
            setter);
        world.getEvents().dashStarted(CharacterEntity.this, reference, fromX, fromY, x, y);
      }

      @Override
      public void stepped(boolean charging, long tags, boolean done, List<String> calls) {
        world.getEvents().guardStepped(CharacterEntity.this, charging, tags, done, calls);
      }
    };
  }

  /**
   * Whether an asker may select, hit or buff the character, as the character answers it. Never
   * while it rides on a parent. While it is a spawned child still immune, no character or tower,
   * and no asker at all. While it is invisible, a character or tower only when it is a building
   * without hit points, and an area's damage from anyone when its row lets that reach it invisible,
   * each while it is not hidden. Otherwise whoever asks while it is not hidden.
   *
   * @param asker the entity that asks, or null for none
   * @param areaQuery true when an area's damage asks about one of its victims
   */
  private boolean accepts(GridEntity asker, boolean areaQuery) {
    if (parent != null) {
      return false;
    }
    boolean character = asker != null && asker.getType() == ReferenceValidator.TYPE_CHARACTER;
    if (unit.timers().isSpawnImmune() && (asker == null || character)) {
      return false;
    }
    if (invisible()) {
      if (character
          && !(areaQuery && getData().allowAreaDamageWhenInvisible())
          && !buildingWithoutHitPoints(asker)) {
        return false;
      }
      return !hidden();
    }
    return !hidden();
  }

  /** Whether an asker is a building whose row has no hit points, as the bombs and bottles are. */
  private boolean buildingWithoutHitPoints(GridEntity asker) {
    WorldEntity entity = world.entityOf(asker);
    return entity != null && entity.getData().building() && entity.getData().hitpoints() == 0;
  }

  /** Whether the character is invisible: a listed buff makes it so. */
  public boolean invisible() {
    return getBuffs().invisibleCount() >= 1;
  }

  /**
   * Hidden while it waits its turn to deploy, which the test asks first, while it tunnels to its
   * placement, in the spawn-pathfinding state, while it routes to a point its ability sent it to,
   * unless its row keeps it visible there, for a row that hides while it does not attack, while its
   * hide counter stands exactly at its hide time, and while its tag word holds the hidden tag,
   * which a hiding run sets. So every hit, area and filter that asks this test passes a unit of a
   * play that still waits by, and the damage entry refuses it, but for an area effect that reaches
   * hidden units.
   */
  @Override
  public boolean hidden() {
    return waiting()
        || underground()
        || getData().hidesWhenNotAttacking()
            && HideHandler.hidden(unit.timers().getHideCounterMs(), getData().hideTimeMs())
        || taggedHidden();
  }

  /**
   * Underground while it tunnels to its placement, in the spawn-pathfinding state, and while it
   * routes to a point its ability sent it to, unless its row keeps it visible there. A game object
   * filter that drops underground objects asks this test, so such a filter drops a tunnelling or
   * routing unit even when it does not drop hidden ones; the hidden test asks it too.
   */
  @Override
  public boolean underground() {
    return tunnelling() || ingamePathfinding() && !getData().ingamePathfindVisible();
  }

  /**
   * Whether one of its side's two champion slots follows it: its side's champion or hero whose
   * ability the player can call, which is the latest copy played and never a clone. Whether the
   * ability is ready is not asked. False outside a match, which has no slots.
   */
  public boolean isActiveChampion() {
    return world.followedByController(this);
  }

  /** Whether its tag word holds the hidden tag. */
  private boolean taggedHidden() {
    return (getView().getFlags() & getView().getFlagBits().hidden()) != 0;
  }

  /** Whether it routes to a point its ability sent it to, in the in-game pathfinding state. */
  private boolean ingamePathfinding() {
    return getView().getState() == GridEntityState.INGAME_PATHFIND;
  }

  /** Whether it tunnels to its placement, in the spawn-pathfinding state. */
  @Override
  protected boolean tunnelling() {
    return getView().getState() == GridEntityState.SPAWN_PATHFIND;
  }

  /**
   * A damage that reaches hidden units reaches it hidden by its hide counter, and while it waits
   * its turn to deploy. One reaching it in its tunnel, routing to a point its ability sent it to,
   * or hidden by its tag, is not modelled.
   */
  @Override
  protected boolean reachableWhileHidden() {
    return !tunnelling() && !ingamePathfinding() && !taggedHidden();
  }

  /**
   * Untouchable while it tunnels, and whenever the game's untouchable test refuses it (see {@link
   * #untouchableByTest(boolean)}). Hiding by its hide counter does not make it untouchable.
   */
  @Override
  boolean untouchable(boolean dashImmunity) {
    return tunnelling() || untouchableByTest(dashImmunity);
  }

  /**
   * The game's untouchable test alone: while it rides on a parent, while it dashes under a row with
   * a dash immunity, and, when asked, while that immunity lasts after the dash. The test asks
   * nothing of the tunnel: a unit in the spawn-pathfinding state, tunnelling to its placement or an
   * evolved Goblin Drill moving underground, is only hidden there.
   */
  @Override
  boolean untouchableByTest(boolean dashImmunity) {
    return parent != null
        || getView().getState() == GridEntityState.DASHING
            && getData().dashImmuneToDamageTimeMs() > 0
        || dashImmunity && unit.timers().getDashImmunityRemainingMs() >= 1;
  }

  /**
   * Whether it dodges damage, as is_dodging_damage asks: dashing under a row with a dash immunity,
   * or with that immunity still counting after the dash. Unlike {@link #untouchable(boolean)} it
   * does not count a tunnel or a parent.
   */
  boolean dodgingDamage() {
    return getView().getState() == GridEntityState.DASHING
            && getData().dashImmuneToDamageTimeMs() > 0
        || unit.timers().getDashImmunityRemainingMs() >= 1;
  }

  /** A dasher that lost its reference resumes, as the state visit's resume does. */
  @Override
  protected void resumeAfterDrop() {
    resume();
  }

  /**
   * Drops the reference through the setter's null path, as the killer's hook does for a row that
   * passes over buffed targets on every hit it lands: the reference kept as the previous one, its
   * bytes cleared and a route prepared; a dasher asked to resume does. The attack time runs on.
   *
   * @return the reference it held, or null for none
   */
  TargetView dropReferenceOnHit() {
    TargetingState t = unit.targeting();
    TargetView before = t.getReference();
    TargetingOutcome outcome = new TargetingOutcome();
    outcome.setRoutePreparer(setter::prepareRoute);
    TargetingVisit.clearReference(t, getView(), outcome);
    if (outcome.isResumeRequested()) {
      resumeAfterDrop();
    }
    return before;
  }

  /**
   * The resume: the state the character should be in now that what held it has ended - moving,
   * standing, or nothing. A dasher that lost its reference asks for it, and so does a tiebreaker's
   * clearing before its kill.
   */
  void resume() {
    ResumeHelper.resume(getView(), unit.stateConfig(), stateQueries(), new ArrayList<>(), setter);
  }

  /**
   * The landing of a dash, as the follower asks for it where the dash ends. Its damage is the row's
   * dash damage at the character's level, under a hit id of its own. With a dash radius it hits the
   * area around the landing point and pushes what it hits; without, it hits the reference alone,
   * when the shared validator accepts it and it is within the attack range widened by 500, along
   * the character's facing, and then resets the attack and reloads the wind-up, so the next hit
   * comes a whole hit speed later; a character that stopped on a cell it may not stand on is moved
   * to the nearest cell off the water, at height 0. Then the moving state is asked for, or, for a
   * row with a landing time, the landing hold starts.
   *
   * <p>The landing is one of the character's attacks for its listening actions (an enchanting
   * buff's count): the dash damage first passes their damage hooks under the landing's hit id, as a
   * damage that is not a crown tower's, before the landing chooses between its area and its single
   * target, and once the landing's hit is done they are told the attack ended, whether or not
   * anything was hit, before the next state is asked for.
   *
   * <p>The single-target hit goes to the same damage entry as a direct hit, which queues it for the
   * holder's damage drain (see {@link HitQueue#dealDirectHit}): its damage lands after every
   * post-hook, so a unit the landing kills keeps its movement visit of that tick, and a unit
   * visited after the dasher still finds it moving. Whether the drain gives a dash's hit the
   * dasher's buff on damage, as it gives a direct hit's, is not traced, and no row has a dash and a
   * buff on damage; such a row is refused.
   */
  private void landDash() {
    UnitData data = getData();
    GridEntity view = getView();
    int damage =
        LevelScaling.scale(
            ScalingGlobals.standard(),
            data.dashDamage(),
            getPackedLevel(),
            ScalingMode.CARD_DAMAGE,
            data.rarity());
    int hitId = world.nextHitId();
    // The listening actions' damage hooks take the dash damage before the landing chooses its
    // path, so the area and the single target both deal the damage they hand back.
    damage = listenedDamage(damage, hitId);
    WorldEntity hit = null;
    boolean area = data.dashRadius() >= 1;
    if (area) {
      world.getDeaths().dashLandingArea(this, damage, hitId);
    } else {
      TargetingState t = unit.targeting();
      TargetView reference = isActive(TARGETING_SLOT) ? t.getReference() : null;
      if (reference != null
          && ReferenceValidator.sharedValidate(
              t,
              reference,
              false,
              data.targetOnlyBuildings(),
              false,
              false,
              ValidatorQueries.standard1v1())
          && RangeTest.referenceInRange(t, reference, DASH_HIT_EXTENSION)) {
        if (data.mayBuffOnDamage()) {
          throw new UnsupportedOperationException(
              name()
                  + " landed its dash's hit with a buff on damage, whose drain for a dash's hit"
                  + " no run holds");
        }
        hit = world.entityOf(reference.getEntity());
        world.getHits().dealDirectHit(this, reference, damage, view.getDirX(), view.getDirY());
        t.clearAttack();
        t.setLoadTimerMs(data.loadTimeMs());
      }
      // Hit or not, a stop on a cell it may not stand on moves it to the nearest cell off the
      // water, at height 0, before it asks for its next state: the moving state's entry prepares
      // its route from where it stands. The dash's end then writes its stop point back, moved off
      // water the same way, so of a stop beside the water or at the arena's edge it keeps no move.
      CellGrid grid = world.getGrid();
      if ((CellTests.cellBlocked(grid, view.getX(), view.getY()) & 1) != 0) {
        int packed =
            Relocation.relocate(
                grid.getWidth(), grid.getHeight(), view.getX(), view.getY(), -1, grid::water);
        view.setX(Relocation.unpackX(packed));
        view.setY(Relocation.unpackY(packed));
        view.setZ(0);
      }
    }
    // The landing's end is an attack's end for the listening actions, hit or not, area or not.
    actionHolder().attackEnded();
    if (data.dashLandingTimeMs() < 1) {
      movementRequests.requestState(GridEntityState.MOVING);
    } else if (view.getBlockCountdownMs() == 0) {
      view.setBlockCountdownMs(LANDING_HOLD_START_MS);
    }
    world.getEvents().dashLanded(this, hit, hit != null || area ? damage : 0, area);
  }

  /**
   * Attaches the character to a parent it rides on, as its parent's spawner makes it: from its next
   * movement visit on it is placed around the parent, and meanwhile nothing can hurt, target or
   * push it.
   *
   * @param parent the character it rides on
   * @param angle its angle on the parent's ring
   */
  void attachTo(CharacterEntity parent, int angle) {
    this.parent = parent;
    this.attachAngle = angle;
    parent.riders.add(this);
    getView().setAttached(true);
    unit.timers().setAttached(true);
  }

  /** The characters riding on this one, in the order they were made. */
  public List<CharacterEntity> riders() {
    return Collections.unmodifiableList(riders);
  }

  /**
   * The holders of the riders an action hands its run on to, as the Giant Buffer's enchanting buff
   * does: none unless the unit's row attaches its children. The game walks the battle's live list,
   * in ascending id, for every character whose parent is this unit; that is each rider still in the
   * live list, in the order they were made.
   */
  @Override
  public List<ActionHolder> actionAttachedChildren() {
    if (!getData().spawnAttach() || riders.isEmpty()) {
      return List.of();
    }
    List<ActionHolder> holders = new ArrayList<>(riders.size());
    for (CharacterEntity rider : riders) {
      if (world.liveObject(rider.getId()) == rider) {
        holders.add(rider.actionHolder());
      }
    }
    return holders;
  }

  /**
   * The last part of the removal notice: a rider whose parent left is let go. It forgets the
   * parent, runs its death slot - not the death handler - and is removed in the same cleanup.
   */
  @Override
  protected void parentRemoved(BattleEntity removed) {
    if (parent == null || parent != removed) {
      return;
    }
    CharacterEntity left = parent;
    parent = null;
    getView().setAttached(false);
    unit.timers().setAttached(false);
    world.getDeaths().parentLeft(this, left);
    released = true;
  }

  /**
   * The state visit's removal request - its own, or a limited spawner's at its limit - or the
   * release by a parent that left.
   */
  @Override
  protected boolean removalRequested() {
    return released || morphed || destroyedAtLimit || unit.timers().isRemovalRequested();
  }

  /** A character's row tags: those its own row sets. */
  @Override
  protected long rowTags() {
    return getData().gameTagsToSet();
  }

  /** True once it has been morphed into another object, which removes it at the next cleanup. */
  private boolean morphed;

  /** Marks the character morphed into another object: it leaves at the closing cleanup. */
  void morphedAway() {
    morphed = true;
  }

  /**
   * Makes the object a surfaced unit morphs into: on its point, at its level and in its lane, in
   * the state its row is made in - a building stands, with no deploy time yet - with the unit's
   * share of its hit points, and, for a building, facing as the unit did. Refused rather than
   * guessed: a unit that rides on another, one that carries buffs, one out of the deploying and
   * waiting states, a row of another rarity, and a morph into anything but a building.
   *
   * @param old the unit that surfaced
   * @param data the row it morphs into
   * @return the new object, not yet handed to the holder
   */
  static CharacterEntity morphedFrom(CharacterEntity old, UnitData data) {
    GridEntity from = old.getView();
    String refused = null;
    if (old.parent != null) {
      refused = "a unit that rides on another";
    } else if (!old.getBuffs().items().isEmpty()) {
      refused = "a unit carrying buffs, which the new object would copy";
    } else if (from.getState() != GridEntityState.DEPLOYING
        && from.getState() != GridEntityState.WAITING_TO_DEPLOY) {
      refused = "a unit out of the deploying and waiting states";
    } else if (old.getData().rarity() != data.rarity()) {
      refused = "a row of another rarity";
    } else if (!data.building()) {
      refused = "a morph into a character";
    }
    if (refused != null) {
      throw new UnsupportedOperationException(
          old.name() + " morphing into " + data.name() + " asks for " + refused + ", not modelled");
    }
    CharacterEntity made =
        new CharacterEntity(
            old.world,
            data,
            old.name() + "_" + data.name(),
            old.side(),
            from.getX(),
            from.getY(),
            PackedLevel.level(old.getPackedLevel()),
            from.getLane(),
            -1);
    // The new object takes the old one's identity.
    made.setIdentity(old.identity().castBuffsUnheld());
    GridEntity view = made.getView();
    view.setState(GridEntityState.STANDING);
    view.setDeployCountdown(0);
    view.setDirX(from.getDirX());
    view.setDirY(from.getDirY());
    made.takeHitPointShare(old);
    // The damage on its way to the old unit passes to the new object through its pending-damage
    // slot, with what is left of its flight.
    made.addPendingDamage(from.getPendingDamageAmount(), from.getPendingDamageDurationMs());
    return made;
  }

  /**
   * Sets a morph's new object deploying through its setter, as the morph sets it to the unit's
   * state: the entry seeds its deploy time, makes its row's riders and its push, and no area
   * object.
   */
  void startDeployingAfterMorph() {
    setter.setState(getView(), GridEntityState.DEPLOYING);
  }

  /**
   * The combat gate a card play's change into the deploying state ends with, as every change of
   * state does: the unit is still deploying, so the gate switches its targeting component off and
   * raises the tag every switch-off raises. Until the gate that ends the deploy switches it on,
   * after the moving state's entry, the unit selects nothing, a taunt's steps leave it alone, and
   * its route preparation reads no reference: a reference a taunt forces onto it while it deploys
   * makes it no route, and its first walking step searches one from where it was placed.
   */
  void deployGate() {
    combatGate(isActive(TARGETING_SLOT), setter::prepareRoute);
  }

  /**
   * What the setter's entry to the deploying state makes of the character's row, in its order: the
   * riders of a row that attaches its spawner's children, then its push on the enemies around it,
   * for a unit that is not a clone. The entry makes no area object for any row. A card play's
   * construction enters the state before it hands the character to the holder, and runs this then;
   * a unit that waits its turn enters it in its state visit once the wait has run out, from
   * whatever state it was in.
   *
   * <p>The push asks the unit whether it is a clone first and makes none for a clone: a Mega
   * Knight's clone, made while the Mega Knight still deploys, enters the state with its clone mark
   * already set and pushes nobody. A spawn of a clone is marked only after its entry, so its entry
   * pushes as any unit's.
   */
  void enteredDeploying() {
    UnitData data = getData();
    if (data.spawnAttach()) {
      world.getSpawns().attachRiders(this);
    }
    if (data.pushesOnDeploy() && !clone) {
      world.spawnPush(this);
    }
  }

  /** True while the character waits its turn to deploy: none of its components is visited. */
  private boolean waiting() {
    return getView().getState() == GridEntityState.WAITING_TO_DEPLOY;
  }

  /**
   * The state visit's answers last built, reused while the two answers that can change between
   * steps are unchanged; null before the first build. See {@link #stateQueries()}.
   */
  private StateQueries stateQueries;

  /** The movement component answer {@link #stateQueries} was built with. */
  private boolean stateQueriesMovement;

  /** The scaled deploy step {@link #stateQueries} was built with. */
  private int stateQueriesDeployStepMs;

  /**
   * What the state visit asks of the character: its team, whether it can hold a route - only with a
   * movement component - and whether it has hit points.
   *
   * <p>The answers are built once and reused, since nearly all of them are fixed for the
   * character's life: its team (the view's side is set only as the view is made), whether it has
   * hit points (the hit points are a final field), the ordinary unit's standing answers, and the
   * hooks, which are bound to the character and read its state when they run. Only two answers can
   * change between steps: the movement component, which a stage change switches, and the deploy
   * step, which the speed buffs scale. Both are read here on every call, and the answers are built
   * again whenever either differs from the one they were built with.
   */
  private StateQueries stateQueries() {
    boolean movement = getView().isMovementComponent();
    int deployStepMs = getBuffs().speed(DEPLOY_STEP_MS);
    if (stateQueries == null
        || stateQueriesMovement != movement
        || stateQueriesDeployStepMs != deployStepMs) {
      stateQueries = buildStateQueries(movement, deployStepMs);
      stateQueriesMovement = movement;
      stateQueriesDeployStepMs = deployStepMs;
    }
    return stateQueries;
  }

  /**
   * The state visit's answers with the two that can change between steps as given.
   *
   * @param movement whether the character has a movement component
   * @param deployStepMs the deploy countdown's step as the speed buffs scale it
   */
  private StateQueries buildStateQueries(boolean movement, int deployStepMs) {
    StateQueries queries = StateQueries.forUnitWithRoute(side() & 1);
    return new StateQueries(
        queries.team(),
        movement,
        queries.gridAllowsRoute(),
        queries.gridRouteFlag(),
        getHitPoints() != null,
        queries.abilityCastActive(),
        this::abilityGate,
        queries.protectedFromDamage(),
        queries.protectionApplies(),
        queries.goalRow(),
        deployStepMs,
        this::notAttackingSection,
        this::kamikazeDrain,
        this::deployEndVisit,
        this::hideVisit,
        this::abilityFired,
        this::castOrient,
        this::landingEnd);
  }

  /**
   * The end of a dash's landing hold, before the moving state is asked for: with the targeting
   * component on, the attack is reset and the wind-up reloaded. The component is read as the gate
   * of the visit before left it, so a freeze or stun that lands on the hold's last tick, which the
   * moving state's gate then switches the component off for, still sees the wind-up reloaded; the
   * load runs down again only once the component is back on.
   */
  private void landingEnd() {
    if (isActive(TARGETING_SLOT)) {
      unit.targeting().clearAttack();
      unit.targeting().setLoadTimerMs(getData().loadTimeMs());
    }
  }

  /**
   * A hiding row's deploy end, right after its resume: the combat gate, then, with its targeting
   * component on, its targeting visit, one tick before that component's own first visit. The hide
   * handler that follows in the same state visit reads the state the targeting visit leaves.
   */
  private void deployEndVisit() {
    stateTailGate();
    if (isActive(TARGETING_SLOT)) {
      targetingComponent.visit();
    }
    world.getEvents().deployEndVisited(this);
  }

  /**
   * The hide handler: one step of the hide counter, by the step the character's speed buffs make of
   * 50, 0 under a stun that stops time.
   */
  private void hideVisit() {
    int state = getView().getState();
    int before = unit.timers().getHideCounterMs();
    int step = getBuffs().speed(StateQueries.TICK_MS);
    List<String> effects = new ArrayList<>();
    int after =
        HideHandler.visit(
            before,
            state,
            step,
            getData().hidesWhenNotAttacking(),
            getData().hideTimeMs(),
            getData().upTimeMs(),
            getData().building(),
            effects);
    unit.timers().setHideCounterMs(after);
    world.getEvents().hideVisited(this, state, before, after, step, effects);
    // A building schedules its row's action beside each effect, on itself with itself as the
    // cause. The state visit runs outside every pending pass, so a row with no delay waits for the
    // building's phase-3 pending pass of the tick.
    for (String effect : effects) {
      String column =
          effect.equals(HideHandler.HIDE_EFFECT) ? "OnDisappearAction" : "OnAppearAction";
      String action =
          effect.equals(HideHandler.HIDE_EFFECT)
              ? getData().onDisappearAction()
              : getData().onAppearAction();
      if (action == null) {
        continue;
      }
      BattleAction row = world.getActions().build(action, world.binding(this));
      world.getEvents().hidingHookScheduled(this, column, row.name());
      actionHolder().schedule(row, ActionHolder.OWN_DELAY, false, actionHolder());
    }
  }

  /**
   * What is_moving() answers for the character: 1 with its movement component on and a speed budget
   * above 0 as it stands now, so a test of its state rather than of its motion - walking yes,
   * attacking, deploying, idle, held by a tag or stunned no.
   */
  int movingAnswer() {
    if (!hasMovementComponent() || !isActive(MOVEMENT_SLOT)) {
      return 0;
    }
    return movementQueries().speedBudget() > 0 ? 1 : 0;
  }

  /**
   * The movement pass's answers for the character as it stands now, reference included: none while
   * its targeting component is off, as while it is set up as a clone and moves apart, when a unit
   * that flies direct paths heads for its route's node rather than for its reference.
   */
  private GridMovementQueries movementQueries() {
    return new GridMovementQueries(
            unit,
            world.getGrid(),
            world.getCosts(),
            world.getRouteFinder(),
            world.getEndpointSelector(),
            world::unitStateOf,
            isActive(TARGETING_SLOT))
        .withBuffs(
            getBuffs().speedPercents(),
            getBuffs().speed(FOLLOWER_STEP),
            getBuffs().overrideChargeRange());
  }

  /**
   * A movement chain over the character's current reference, for one visit or one preparation. The
   * battle reads none of the chain's announcement names, so the chain records none: a visit with
   * neighbours would otherwise grow a list of dozens of names that is dropped with the chain.
   */
  private MovementChain movementChain() {
    return movementChain(movementQueries());
  }

  private MovementChain movementChain(GridMovementQueries queries) {
    return new MovementChain(
            unit.movement(),
            getView(),
            world.getGrid(),
            unit.movementConfig(),
            world.getMovementGlobals(),
            queries.reference(),
            world.getNeighbourQuery(),
            queries)
        .withRequests(movementRequests)
        .withoutMarkers();
  }

  /**
   * Refuses the hits of several targets and the buffs on damage no reference holds: a third target,
   * whose lookup skips the second's pick; a list of unique targets, which no row sets; and a buff
   * on damage over an area, which no row with one has. A unit that fires hands its hit to its
   * projectile, so its own buff on damage is never applied: the Witch Mother's curse comes from her
   * projectile's target buff.
   */
  @Override
  protected void refuseHit() {
    UnitData data = getData();
    // An attack sequence entry's number of targets stands in for the row's while it is selected.
    for (AttackSequence.Entry entry : data.attackSequence().entries()) {
      int targets = entry.customMultipleTargets();
      if (targets >= 3 || targets >= 2 && data.uniqueMultipleTargets()) {
        throw new UnsupportedOperationException(
            name()
                + " has an attack sequence entry that hits with CustomMultipleTargets "
                + targets
                + (data.uniqueMultipleTargets() ? " unique" : "")
                + ", which is not modelled");
      }
    }
    if (data.multipleTargets() >= 3
        || data.multipleTargets() >= 2 && data.uniqueMultipleTargets()
        || data.mayBuffOnDamage() && data.projectile() == null && data.areaDamageRadius() >= 1) {
      throw new UnsupportedOperationException(
          name()
              + " hits with MultipleTargets "
              + data.multipleTargets()
              + (data.uniqueMultipleTargets() ? " unique" : "")
              + " and BuffOnDamage "
              + data.buffOnDamage()
              + " over "
              + data.areaDamageRadius()
              + ", which are not modelled");
    }
  }

  /**
   * The end of a Kamikaze row's hit, after its direct hit or its launch, landed or not: the unit
   * kills itself with its whole hit points, as its own attacker on its own side, so its death slot
   * runs in the same pass and it leaves at the tick's closing cleanup; a projectile it launched
   * flies on without it. Before the kill, every buff instance it carries whose row has a death
   * spawn is deleted, without its death spawn or its remove action (see {@link
   * BuffComponent#deleteDeathSpawns()}). On client 17 data none is put back before the kill: the
   * buff apply refuses a death spawn buff on a unit whose hit has ended so (see {@link
   * BattleWorld#isDeathSpawnBuffRefusedAfterKamikaze()}). A shield of its own would take the kill,
   * which is not modelled.
   *
   * <p>A row with a Kamikaze time only marks its hit ended: it deletes no buff, drains no shield
   * and kills nothing, and its state visit drains its hit points from this tick on, while its hits
   * go on landing.
   */
  @Override
  protected void hitEnded() {
    if (!getData().kamikaze()) {
      return;
    }
    kamikazeHitEnded = true;
    if (getData().kamikazeTimeMs() != 0) {
      world.getEvents().kamikazeHitEnded(this, false);
      return;
    }
    // A curse it carries (the Witch Mother's, the Goblin Curse's) is deleted first, so its kill
    // makes no death spawn for it.
    getBuffs().deleteDeathSpawns();
    if (getHitPoints() == null || getHitPoints().getShield() > 0) {
      throw new UnsupportedOperationException(
          name() + " ends a Kamikaze hit without hit points or with a shield, not modelled");
    }
    world.getEvents().kamikazeHitEnded(this, true);
    world.getHits().kamikazeKill(this);
  }

  /**
   * The drain of a Kamikaze row with a time, once its hit has ended: each state visit takes its
   * maximum hit points over its time in visits, at least one, with itself as the attacker, until it
   * dies, which runs its death as its own killer. Each step is queued for the tick's damage drain,
   * where it lands and where the death runs. A row without hit points would be removed instead and
   * one carrying a shield would have it taken first; no row does either, so both are refused.
   */
  private void kamikazeDrain() {
    if (getData().kamikazeTimeMs() < 1 || !kamikazeHitEnded) {
      return;
    }
    if (getHitPoints() == null || getHitPoints().getShield() > 0) {
      throw new UnsupportedOperationException(
          name() + " drains as a Kamikaze row without hit points or with a shield, not modelled");
    }
    int visits = getData().kamikazeTimeMs() / StateQueries.TICK_MS;
    int share = FixedMath.divOrZero(getHitPoints().getMaximum(), visits);
    // At least one, as an unsigned comparison takes it.
    world.getHits().kamikazeDrain(this, Integer.compareUnsigned(share, 1) > 0 ? share : 1);
  }

  /** The progress of the character's charge, while its movement component is on. */
  @Override
  protected int chargeProgress() {
    return isActive(MOVEMENT_SLOT) ? unit.movement().getChargeProgress() : HitQueries.NO_CHARGE;
  }

  /**
   * The damage of the character's charged hit at its level: the DamageSpecialOverride of the attack
   * sequence entry the index selects, at any length of the order, when it is 0 or more; otherwise
   * its row's special damage. Both scale alike, as a card's damage by the row's rarity.
   */
  @Override
  protected int chargedDamage() {
    int base = getData().damageSpecial();
    AttackSequence sequence = getData().attackSequence();
    int index = getTargeting().getAttackSequenceIndex();
    if (index >= 0 && index < sequence.order().size() && !sequence.entries().isEmpty()) {
      int override = sequence.entryAt(index).damageSpecialOverride();
      if (override >= 0) {
        base = override;
      }
    }
    return LevelScaling.scale(
        ScalingGlobals.standard(),
        base,
        getPackedLevel(),
        ScalingMode.CARD_DAMAGE,
        getData().rarity());
  }

  /**
   * The charge reset a buff that gives a charge range makes as its instance is listed: the charge
   * starts from 0 for a row without a charge range of its own, which tracked none. A character that
   * fires, whose charged shot is not established, is refused.
   *
   * @param instance the instance just listed
   */
  void buffChargeReset(BuffInstance instance) {
    if (getData().hasProjectile()) {
      throw new UnsupportedOperationException(
          name()
              + " takes "
              + instance.getBuff().name()
              + ", a charge range on a unit that fires, whose charged shot is not established");
    }
    int before = unit.movement().getChargeProgress();
    resetCharge();
    world.getEvents().buffChargeReset(this, instance, before, unit.movement().getChargeProgress());
  }

  /**
   * The charge reset: the progress back to 0 for a row with a charge range or a character a listed
   * buff gives one, and to no charge otherwise, and the targeting component's strike-now byte
   * cleared.
   */
  @Override
  protected void resetCharge() {
    boolean charges = getData().chargeRange() != 0 || getBuffs().overrideChargeRange() != 0;
    unit.movement().setChargeProgress(charges ? 0 : MovementState.CHARGE_INACTIVE);
    unit.targeting().setChargeStrike(false);
  }

  /**
   * The entity state visit: the deploy countdown and every other per-tick state transition. A
   * spawned child's immunity is counted here, and once it clears the child accepts attackers again.
   * A building's deploy ends in the standing state through the resume, and its targeting component
   * visits it from the next tick. Where the visit reaches its spawner block, the spawner runs, and
   * where it reaches its tail, the combat gate: a dead character drops its reference there.
   */
  @Override
  protected void postHook() {
    // The visit's record is read only below, before this hook returns, and the holder runs each
    // entity's hook once a step and never inside another: one list per character, cleared here,
    // serves every step.
    List<String> calls = stateCalls;
    calls.clear();
    EntityStateVisit.stateVisit(
        getView(),
        unit.timers(),
        unit.movement(),
        unit.stateConfig(),
        StateVisitGlobals.standard(),
        stateQueries(),
        calls,
        setter);
    // The visit's removal of an object without hit points - the resume at the end of a bomb's
    // deploy - calls its death slot, without the death handler.
    if (calls.contains("remove")) {
      world.getDeaths().deathAtRemoval(this);
    }
    if (calls.contains("elixir")) {
      collectElixir();
    }
    // A unit that surfaced morphs into its row's morph, which is made, queued and deploying.
    if (calls.contains("spawn_pathfind_morph")) {
      world.getSpawns().morph(this);
    }
    if (calls.contains("spawner")) {
      spawner();
    }
    // The visit's tail call: the combat gate.
    if (!calls.isEmpty() && calls.get(calls.size() - 1).equals("visit_tail")) {
      stateTailGate();
    }
  }

  /** The combat gate, as the state visit's tail and a change into or out of a cast run it. */
  private void stateTailGate() {
    combatGate(isActive(TARGETING_SLOT) && !deploying() && !waiting(), setter::prepareRoute);
  }

  /**
   * The ability gate: whether a requested ability may start now. It may when the unit has an
   * ability, is not a champion's clone, can act - its targeting component on - is in none of the
   * states from dashing to the follow-up's, carries neither the postponing nor the disabling tag,
   * and the ability does something: with every other effect refused as it is requested, it buffs
   * the unit, creates an area effect, runs an activation action, switches lanes or leaves a
   * character behind, or it only dashes and the unit's reference lies within its dash range.
   */
  private boolean abilityGate() {
    AbilityData ability = getData().ability();
    if (ability == null || !isActive(TARGETING_SLOT)) {
      return false;
    }
    int state = getView().getState();
    if (state >= GridEntityState.DASHING && state <= GridEntityState.COMPONENTS_DISABLED) {
      return false;
    }
    if ((getView().getFlags()
            & (getView().getFlagBits().abilityPostponed()
                | getView().getFlagBits().abilityDisabled()))
        != 0) {
      return false;
    }
    if (hasEffect(ability)) {
      return true;
    }
    // An ability that only dashes waits for a reference within its dash range.
    TargetView reference = unit.targeting().getReference();
    if (ability.dashRange() < 1 || reference == null) {
      return false;
    }
    int squared =
        FixedMath.squaredDistance(getView().getX(), getView().getY(), reference.x(), reference.y());
    return squared <= ability.dashRange() * ability.dashRange();
  }

  /**
   * Whether the ability does something as it fires that opens its gate without a dash: it buffs the
   * unit, creates an area effect, runs an activation action, switches lanes or leaves a character
   * behind.
   */
  private static boolean hasEffect(AbilityData ability) {
    return ability.buff() != null
        || ability.areaEffectObject() != null
        || ability.onActivationAction() != null
        || ability.switchLanes()
        || ability.activationSpawnCharacter() != null;
  }

  /**
   * Puts the cost of a use of an ability row with RefundUntilDelivered or RefundUntilGroupDelivered
   * on the unit paid for, as its champion slot hears of the paid ability; a later use's cost and
   * mark replace it. A building paid for is refused: where the cost would ride on it and whether it
   * gives it back was not traced.
   *
   * @param mana the cost, in whole elixir
   * @param group true for RefundUntilGroupDelivered: the cost is marked as the group chain's
   */
  void carryUndeliveredCost(int mana, boolean group) {
    if (getData().building()) {
      throw new UnsupportedOperationException(
          name()
              + " is a building paid for an ability with RefundUntilDelivered, which is not"
              + " modelled");
    }
    undeliveredCost = mana;
    undeliveredGroupCost = group;
  }

  /**
   * An ActionAbilityDelivered ran on the unit: the cost of its ability's use no longer rides on it,
   * so its leaving gives nothing back. A unit in a group chain then walks the chain from its first
   * unit and takes the cost off every unit whose cost is marked as the group's: the evolved Archer
   * Queen's rangers deliver her ability as theirs fires.
   */
  @Override
  public void abilityDelivered() {
    undeliveredCost = 0;
    undeliveredGroupCost = false;
    if (!chained) {
      return;
    }
    for (CharacterEntity member = chainHead(); member != null; member = member.chainNext) {
      if (member.undeliveredGroupCost) {
        member.undeliveredCost = 0;
        member.undeliveredGroupCost = false;
      }
    }
  }

  /**
   * The unit leaves the live list: a cost of an undelivered use still on it is taken off. A cost
   * marked as the group's, on a unit still in its group chain, is handed on, still marked: to the
   * chain's first unit, or, when the unit is that first unit, to the unit after it; it is given
   * back only when no other unit is left in the chain. Any other cost is given back to the king of
   * the side the unit stands on now, whole elixir up to the cap, the rest counted as wasted. All of
   * it before its running actions hear that it leaves, while it is still linked in its chain.
   */
  @Override
  protected void leaving() {
    if (undeliveredCost >= 1) {
      int cost = undeliveredCost;
      CharacterEntity heir = undeliveredGroupCost && chained ? groupCostHeir() : null;
      undeliveredCost = 0;
      undeliveredGroupCost = false;
      if (heir != null) {
        heir.undeliveredCost = cost;
        heir.undeliveredGroupCost = true;
        world.getEvents().undeliveredCostHandedOn(this, heir, cost);
      } else {
        world.undeliveredCostReturned(this, cost);
      }
    }
    super.leaving();
  }

  /**
   * The unit of the character's group chain a group cost passes to as the character leaves: the
   * chain's first unit, or the unit after the character when it is that first unit; null when it is
   * alone in the chain.
   */
  private CharacterEntity groupCostHeir() {
    CharacterEntity head = chainHead();
    return head != this ? head : chainNext;
  }

  /**
   * An ActionUseAbility ran on the character: with an ability it requests it, as a paid use's
   * champion slot does ({@link #requestAbility}); without one nothing happens. A character a
   * champion slot of its king follows would be paid for and used as by a player's ability command
   * instead, which no row asks for: refused.
   */
  @Override
  public void useAbility(UseAbility action) {
    if (getData().ability() == null) {
      return;
    }
    if (followingSlot() != null) {
      throw new UnsupportedOperationException(
          action.name()
              + " uses the ability of "
              + name()
              + ", which a champion slot follows and would pay for, not modelled");
    }
    requestAbility();
  }

  /** Whether a requested ability waits on the unit for its gate to open. */
  public boolean abilityPending() {
    return unit.timers().isAbilityReady();
  }

  /**
   * The visits left before the ability's effect fires, counted on through the cast and kept after
   * it: below zero once it has fired.
   */
  public int abilityWarningCountdown() {
    return unit.timers().getAbilityWarningCountdown();
  }

  /**
   * Requests the unit's ability, as a friend collector does: with the gate open the unit enters the
   * casting state now, through its setter, and is tagged ABILITY_CASTED for one step (read from the
   * next tag recompute, so on its own step when the request comes in the command pass); shut, the
   * ability is left pending, which the state visit's pending branch turns into the cast on the
   * first visit the gate opens, without that tag. A unit without an ability does nothing. An
   * ability whose columns the battle does not model, or that keeps a buff on a unit waiting to
   * cast, is refused, and so is a lane switch for a row that stays visible while it routes across,
   * which no reference holds. So is an ability with none of the effects the gate counts and no
   * dash: its gate would never open, the request left pending for good, and no row of the tables
   * has that shape.
   */
  public void requestAbility() {
    AbilityData ability = getData().ability();
    if (ability == null) {
      return;
    }
    if (!ability.unmodelledColumns().isEmpty()) {
      throw new UnsupportedOperationException(
          name()
              + " casts "
              + ability.name()
              + ", which sets columns the battle does not model: "
              + ability.unmodelledColumns());
    }
    // A building casts as a troop does: the Goblins hero's banner, the only building with an
    // ability, enters the casting state through the same setter, and its trigger delay fires its
    // activation group, the second wave of goblins and the banner's own kill.
    if (ability.switchLanes() && getData().ingamePathfindVisible()) {
      throw new UnsupportedOperationException(
          name()
              + " casts "
              + ability.name()
              + " and stays visible as it routes across, which is not modelled");
    }
    if (!hasEffect(ability) && ability.dashRange() < 1) {
      throw new UnsupportedOperationException(
          name() + " casts " + ability.name() + " with no effect and no dash, not modelled");
    }
    boolean now = abilityGate();
    world.getEvents().abilityRequested(this, now);
    if (now) {
      setter.setState(getView(), GridEntityState.CASTING);
      // Only the data reads it: the hero Mini Pekka's level timer stops on it.
      getView()
          .setPendingFlags(getView().getPendingFlags() | getView().getFlagBits().abilityCasted());
      return;
    }
    // Left pending, a dash ability puts its pending buff on the unit until its gate opens.
    if (ability.pendingBuff() != null) {
      throw new UnsupportedOperationException(
          name()
              + "'s "
              + ability.name()
              + " is left pending with "
              + ability.pendingBuff()
              + ", which no reference holds");
    }
    getView()
        .setPendingFlags(
            getView().getPendingFlags() | getView().getFlagBits().abilityCooldownPaused());
    unit.timers().setAbilityReady(true);
  }

  /**
   * The facing an ability with a cast orientation gives the unit, as its cast starts and on every
   * step of the cast before the countdowns step: its CastOrientationAngleExpression read in the
   * unit's context, an angle in degrees, 90 along the length toward the top and 270 toward the
   * bottom. The facing is the angle's cosine and sine over 1024, each a quarter of it truncated
   * toward zero, then scaled to the facing's length. A negative angle leaves the facing as it is.
   * Nothing else of the cast reads the expression.
   */
  private void castOrient() {
    AbilityData ability = getData().ability();
    if (ability == null || ability.castOrientationExpression() == null) {
      return;
    }
    int angle = world.binding(this).expression(ability.castOrientationExpression()).getAsInt();
    if (angle < 0) {
      return;
    }
    int[] facing = {FixedMath.sine1024(angle + 90) / 4, FixedMath.sine1024(angle) / 4};
    FixedMath.normalize(facing, MovementState.DIRECTION_SCALE);
    getView().setDirX(facing[0]);
    getView().setDirY(facing[1]);
  }

  /**
   * The ability's effect, on the visit its trigger delay reaches zero. It does not dash: the game
   * reads the dash range only in the gate that lets the ability start, and the Golden Knight, whose
   * ability row names both a dash range and an activation action, dashes through that action's
   * dashing attack chain instead. Its activation action, scheduled on the unit, the unit as its
   * cause, which from the post-hooks waits for the phase-3 pending pass; its buff, applied to the
   * unit itself for its time, at the unit's level, the unit its parent and its source; its lane
   * switch, which ends the cast; the character it leaves on the unit's spot; the area effect it
   * creates at the unit, given the lifetime its souls buy for an ability that collects them; then
   * its follow-up state, which ends the cast too. Its other effects are refused as it is requested.
   *
   * <p>It runs inside the state visit, after the cast's two countdowns step and before the cast's
   * end is tested, so the rest of the visit sees the state it leaves: a unit it took out of the
   * casting state is not stood up by the cast's end.
   */
  private void abilityFired() {
    AbilityData ability = getData().ability();
    world.getEvents().abilityFired(this);
    if (ability.onActivationAction() != null) {
      BattleAction action =
          world.getActions().build(ability.onActivationAction(), world.binding(this));
      actionHolder().schedule(action, ActionHolder.OWN_DELAY, false, actionHolder());
    }
    if (ability.buff() != null) {
      world.getEvents().abilityBuffed(this, ability.buff(), ability.buffTimeMs(), getPackedLevel());
      getBuffs()
          .apply(
              world.buffData(ability.buff()),
              ability.buffTimeMs(),
              getPackedLevel(),
              this,
              side(),
              this);
    }
    if (ability.switchLanes()) {
      switchLanes();
    }
    if (ability.activationSpawnCharacter() != null) {
      world.getSpawns().activationSpawn(this, ability.activationSpawnCharacter());
    }
    if (ability.areaEffectObject() != null) {
      AreaEffectEntity areaEffect = world.abilityAreaEffect(this, ability.areaEffectObject());
      if (ability.soulsFromDeaths()) {
        if (ability.resurrectBaseCount() >= 1) {
          spendSouls(ability, areaEffect);
        }
      } else if (ability.resurrectChargesExpression() != null) {
        spendCharges(ability, areaEffect);
      }
    }
    if (ability.abilityStateDurationMs() >= 1) {
      enterFollowUp();
    }
  }

  /**
   * The souls an ability that collects them spends on the area effect it created: the area effect
   * makes ResurrectBaseCount characters and one more for each soul, at most SpawnLimit, so its
   * lifetime is one SpawnInterval for each after the first and its SpawnInitialDelay; the souls are
   * cleared.
   */
  private void spendSouls(AbilityData ability, AreaEffectEntity areaEffect) {
    int count = Math.min(souls + ability.resurrectBaseCount(), ability.spawnLimit());
    AreaEffectData row = areaEffect.getData();
    int lifetime = row.spawnIntervalMs() * (count - 1) + row.spawnInitialDelayMs();
    areaEffect.overrideLifetime(lifetime);
    world.getEvents().soulsSpent(this, areaEffect, souls, count, lifetime);
    souls = 0;
  }

  /**
   * The charges an ability with a charges expression spends on the area effect it created: its
   * charges expression, read in the unit's context (the Skeleton King's
   * SkeletonKing_ResurrectCharges, the souls its drains have brought in), adds to
   * ResurrectBaseCount, at most SpawnLimit in all, and the area effect's lifetime is one
   * SpawnInterval for each character after the first and its SpawnInitialDelay. Then the ability's
   * reset action is scheduled on the unit, the unit its cause, as its activation action is: the
   * Skeleton King's writes the variable back to 0.
   */
  private void spendCharges(AbilityData ability, AreaEffectEntity areaEffect) {
    int charges = world.binding(this).expression(ability.resurrectChargesExpression()).getAsInt();
    int count = Math.min(ability.resurrectBaseCount() + charges, ability.spawnLimit());
    AreaEffectData row = areaEffect.getData();
    int lifetime = row.spawnIntervalMs() * (count - 1) + row.spawnInitialDelayMs();
    areaEffect.overrideLifetime(lifetime);
    world.getEvents().soulsSpent(this, areaEffect, charges, count, lifetime);
    if (ability.spawnCountResetAction() != null) {
      BattleAction reset =
          world.getActions().build(ability.spawnCountResetAction(), world.binding(this));
      actionHolder().schedule(reset, ActionHolder.OWN_DELAY, false, actionHolder());
    }
  }

  /**
   * The soul count, as the death notice tells the unit of a death. It counts one for a unit whose
   * ability collects souls - ResurrectBaseCount set - that is not a clone and is the copy a
   * champion controller of its side follows, for the death of a unit of its own side under
   * ResurrectOwnTroops or of the other side under ResurrectEnemies, that does not ignore
   * resurrection and is not a building, while the base count and its souls stay below SpawnLimit.
   * Its own death counts too, as it dies. Only an ability row without a charges expression counts
   * (soulsFromDeaths).
   *
   * @param dying the object dying
   */
  void countSoul(WorldEntity dying) {
    AbilityData ability = getData().ability();
    if (!countsSouls()) {
      return;
    }
    if (!world.followedByController(this)) {
      return;
    }
    boolean sameTeam = (dying.side() & 1) == (side() & 1);
    boolean eligible = sameTeam ? ability.resurrectOwnTroops() : ability.resurrectEnemies();
    if (!eligible
        || dying.getData().ignoreResurrect()
        || dying.getTargetView().building()
        || ability.resurrectBaseCount() + souls >= ability.spawnLimit()) {
      return;
    }
    souls++;
    world.getEvents().soulCounted(this, dying, souls);
  }

  /**
   * Whether the unit counts the deaths it hears of as souls: its ability collects them, with a base
   * count, and it is no clone. An ability with a charges expression counts no death on the unit:
   * its souls are drained by actions.
   */
  boolean countsSouls() {
    AbilityData ability = getData().ability();
    return ability != null
        && ability.soulsFromDeaths()
        && ability.resurrectBaseCount() > 0
        && !clone;
  }

  /**
   * The ability's follow-up state: the unit enters it, its countdown seeded, and the state visit
   * that ran the effect takes its first step. While it lasts the combat gate keeps the targeting
   * component off, the reference kept, and the ability's tags are on the unit from the next tick.
   */
  private void enterFollowUp() {
    setter.setState(getView(), GridEntityState.ABILITY_FOLLOW_UP);
    world.getEvents().abilityStateEntered(this, unit.timers().getAbilityCountdown());
  }

  /**
   * The lane switch: the unit is aimed at the mirror of its position across the arena's width, its
   * own length kept, moved 250 inside the arena and off water by the relocation, and sent there in
   * the in-game pathfinding state, its movement component switched on. Entering that state ends the
   * cast, whose cast time never runs out. The unit does not move on this tick.
   */
  private void switchLanes() {
    GridEntity view = getView();
    int x = world.getGrid().getWidth() * TileMap.CELL_UNITS - view.getX();
    int y = view.getY();
    int packed =
        Relocation.relocate(
            world.getGrid().getWidth(),
            world.getGrid().getHeight(),
            x,
            y,
            -1,
            world.getGrid()::water);
    int toX = Relocation.unpackX(packed);
    int toY = Relocation.unpackY(packed);
    switchComponent(MOVEMENT_SLOT, true);
    unit.movement().setExplicitX(toX);
    unit.movement().setExplicitY(toY);
    TargetView reference = unit.targeting().getReference();
    setter.setState(view, GridEntityState.INGAME_PATHFIND);
    world.getEvents().lanesSwitched(this, x, y, toX, toY, reference);
  }

  /**
   * Whether a chain's next target beyond the back-dash radius must lie ahead along the side's
   * direction, rather than along the chain's first dash: so in the standard game.
   */
  private static final boolean GOLDEN_KNIGHT_ONLY_DASH_FORWARD = true;

  /** Whether a chain stops when its current target is a crown tower: so in the standard game. */
  private static final boolean LOGIC_CHAIN_DASH_STOP_AT_TOWER = true;

  /**
   * The neighbour query: every character of the live list, in its order, the unit itself among
   * them, whose centre lies within the radius of the point.
   */
  private List<WorldEntity> neighbours(int x, int y, int radius) {
    List<WorldEntity> found = new ArrayList<>();
    long reach = (long) radius * radius;
    for (BattleEntity entity : world.getHolder().entities()) {
      if (entity instanceof WorldEntity other) {
        long dx = Math.abs((long) other.getView().getX() - x);
        long dy = Math.abs((long) other.getView().getY() - y);
        if (dx <= radius && dy <= radius && dx * dx + dy * dy <= reach) {
          found.add(other);
        }
      }
    }
    return found;
  }

  /**
   * The unit's dash onto an object, as a dashing attack chain begins it: its movement component
   * switched on, its dash ended, the object taken as its reference through the setter's re-check,
   * and its dash started at the object's point, stopping short of it by the object's collision
   * radius.
   */
  void dashOnto(WorldEntity target) {
    switchComponent(MOVEMENT_SLOT, true);
    dashReset();
    SelectionChain selection = unit.selection();
    ReferenceSetter.setReference(
        unit.targeting(),
        target.getTargetView(),
        false,
        false,
        false,
        selection,
        selection.getOutcome());
    chainedDashStart(
        target.getView().getX(), target.getView().getY(), target.getView().getCollisionRadius());
  }

  /**
   * A dash's start for a unit whose dashes chain, as a dashing attack chain or its own chain makes
   * it: unless the unit may not dash, the chain's count goes up, its reference joins the hit list,
   * and the first dash's vector is kept; then the dash itself starts, toward the point, stopping
   * short of it by the radius and in reach of the reference.
   */
  private void chainedDashStart(int x, int y, int radius) {
    GridEntity view = getView();
    if ((view.getFlags() & view.getFlagBits().noDash()) != 0) {
      return;
    }
    TargetingState t = unit.targeting();
    TargetView reference = t.getReference();
    int fromX = view.getX();
    int fromY = view.getY();
    if (getData().dashCount() >= 1) {
      t.setDashChainCount(t.getDashChainCount() + 1);
      t.getHitTargetIds().add(reference.id());
      if ((t.getDashFirstX() | t.getDashFirstY()) == 0) {
        t.setDashFirstX(x - fromX);
        t.setDashFirstY(y - fromY);
      }
    }
    DashStart.start(
        view,
        isActive(MOVEMENT_SLOT) ? unit.movement() : null,
        unit.movementConfig(),
        x,
        y,
        radius,
        1,
        world.getGrid().getWidth(),
        world.getGrid().getHeight(),
        setter);
    world.getEvents().dashStarted(this, reference, fromX, fromY, x, y);
    world.getEvents().chainDashStarted(this, fromX, fromY, x, y, radius);
  }

  /**
   * The dash's end, and the targeting component's reset as it is switched off: the chain's count
   * and first vector cleared and, for a unit whose dashes chain, the hit list emptied and the
   * reference given up.
   */
  private void dashReset() {
    TargetingState t = unit.targeting();
    t.setDashChainCount(0);
    t.setDashFirstX(0);
    t.setDashFirstY(0);
    if (getData().dashCount() >= 1) {
      t.getHitTargetIds().clear();
      SelectionChain selection = unit.selection();
      ReferenceSetter.setReference(t, null, false, false, false, selection, selection.getOutcome());
    }
  }

  /**
   * A chain's next dash, as the unit leaves the dashing state for the moving state with fewer
   * dashes made than its count. The neighbour query around the landing point over the secondary
   * range, or the greatest dash range without one: each object but the current reference asked of
   * the validator, which refuses every target the chain has hit, and measured; the nearest is taken
   * within the back-dash radius, and beyond it only ahead along the side's direction, or anywhere
   * before a first dash, or, with the forward-only global clear, along the first dash. A crown
   * tower as the current reference stops the chain. The winner becomes the reference and the next
   * dash starts at its point, stopping at it.
   *
   * @return true when a next dash started
   */
  private boolean chainDash(int newState) {
    TargetingState t = unit.targeting();
    UnitData data = getData();
    if (newState != GridEntityState.MOVING) {
      return false;
    }
    int count = t.getDashChainCount();
    TargetView reference = t.getReference();
    if (count < 1 || count >= data.dashCount()) {
      world.getEvents().chainDashEnded(this, count, reference);
      return false;
    }
    GridEntity view = getView();
    int x = view.getX();
    int y = view.getY();
    int radius = data.dashSecondaryRange() > 0 ? data.dashSecondaryRange() : data.dashMaxRange();
    int backSquared = data.backDashRadius() * data.backDashRadius();
    SelectionChain selection = unit.selection();
    WorldEntity best = null;
    int bestSquared = Integer.MAX_VALUE;
    for (WorldEntity other : neighbours(x, y, radius)) {
      if (other.getTargetView() == reference) {
        continue;
      }
      if (!selection.validate(other.getTargetView(), ReferenceValidator.MODE_TAKE)) {
        continue;
      }
      int squared = FixedMath.squaredDistance(x, y, other.getView().getX(), other.getView().getY());
      if (squared > bestSquared) {
        continue;
      }
      if (squared > backSquared) {
        int dy = other.getView().getY() - y;
        if (!GOLDEN_KNIGHT_ONLY_DASH_FORWARD) {
          int dx = other.getView().getX() - x;
          if (dx * t.getDashFirstX() + t.getDashFirstY() * dy < 0) {
            continue;
          }
        } else if ((t.getDashFirstX() | t.getDashFirstY()) != 0) {
          int sign = (side() & 1) == 0 ? 1 : -1;
          if (sign * dy < 0) {
            continue;
          }
        }
      }
      best = other;
      bestSquared = squared;
    }
    if (best == null
        || reference != null && reference.crownTower() && LOGIC_CHAIN_DASH_STOP_AT_TOWER) {
      world.getEvents().chainDashEnded(this, count, reference);
      return false;
    }
    world.getEvents().chainDashed(this, best, count, x, y);
    ReferenceSetter.setReference(
        t, best.getTargetView(), false, false, false, selection, selection.getOutcome());
    chainedDashStart(best.getView().getX(), best.getView().getY(), 0);
    return true;
  }

  /**
   * What a friend-collecting run of the unit asks of the battle: the object query around it, the
   * live list by id, the guarded squared distance from it, its tag and hit speed, the target locks,
   * its ability, and the hooks and projectiles the run schedules and fires.
   */
  @Override
  public FriendCollecting friendCollecting() {
    return new FriendCollecting() {
      @Override
      public int ownerId() {
        return getId();
      }

      @Override
      public List<Integer> query(int radius, GameObjectFilter filter) {
        List<Integer> ids = new ArrayList<>();
        for (WorldEntity entity : world.objectQuery(CharacterEntity.this, radius, filter)) {
          ids.add(entity.getId());
        }
        return ids;
      }

      @Override
      public boolean found(int id) {
        return world.liveObject(id) instanceof CharacterEntity;
      }

      @Override
      public int squaredDistance(int id) {
        GridEntity other = ((WorldEntity) world.liveObject(id)).getView();
        return FixedMath.squaredDistance(
            getView().getX(), getView().getY(), other.getX(), other.getY());
      }

      @Override
      public boolean noAttack() {
        return (getView().getFlags() & getView().getFlagBits().noAttack()) != 0;
      }

      @Override
      public int hitSpeed(int stepMs) {
        return getBuffs().hitSpeed(stepMs);
      }

      @Override
      public TargetLocks locks() {
        return world.locks();
      }

      @Override
      public void requestAbility() {
        CharacterEntity.this.requestAbility();
      }

      @Override
      public void schedule(int targetId, BattleAction action) {
        WorldEntity target = (WorldEntity) world.liveObject(targetId);
        BattleAction built = world.getActions().build(action.name(), world.binding(target));
        target.actionHolder().schedule(built, ActionHolder.OWN_DELAY, false, actionHolder());
      }

      @Override
      public void launch(ProjectileData projectile, int friendId) {
        world.launchAt(CharacterEntity.this, projectile, (WorldEntity) world.liveObject(friendId));
      }
    };
  }

  /**
   * What the evolved Musketeer's snipe asks of the battle about the character: its targeting
   * component, tags and buffs, the box it looks in, the validator, where objects stand, its
   * reference and the reach of its row; the reference it takes through the setter or drops as it
   * stands, and LOCK_TARGET it raises.
   */
  @Override
  public MusketeerSnipe.Host snipeHost(MusketeerSnipe action) {
    return new MusketeerSnipe.Host() {
      @Override
      public boolean targetingOn() {
        // The deploy, and the wait before it, keep the targeting component off.
        return isActive(TARGETING_SLOT) && !deploying() && !waiting();
      }

      @Override
      public boolean lockTargetTagged() {
        GridEntity view = getView();
        return (view.getFlags() & view.getFlagBits().lockTarget()) != 0;
      }

      @Override
      public boolean referenceLockedByBuff() {
        TargetingState t = unit.targeting();
        return t.getReference() != null && t.getTargetLockingBuffs() > 0;
      }

      @Override
      public boolean hitsStopped() {
        return getBuffs().hitSpeed(SNIPE_HIT_STEP) == 0;
      }

      @Override
      public List<Integer> candidates(
          int halfWidth, int halfLength, int minimumRange, GameObjectFilter filter) {
        GridEntity at = getView();
        long reach = (long) at.getCollisionRadius() + minimumRange;
        long reachSquared = reach * reach;
        List<long[]> kept = new ArrayList<>();
        for (WorldEntity object :
            world.rectangleQuery(
                side(), getData().name(), at.getX(), at.getY(), halfWidth, halfLength, filter)) {
          GridEntity view = object.getView();
          long dx = view.getX() - at.getX();
          long dy = view.getY() - at.getY();
          long radius = view.getCollisionRadius();
          long beyond = Math.max(0, dx * dx + dy * dy - radius * radius);
          if (minimumRange >= 1 && reachSquared > beyond) {
            continue;
          }
          kept.add(new long[] {dx * dx + dy * dy, object.getId()});
        }
        // Nearest first; the sort is stable, so objects at one distance keep the box's order.
        kept.sort(Comparator.comparingLong(candidate -> candidate[0]));
        List<Integer> ids = new ArrayList<>();
        for (long[] candidate : kept) {
          ids.add((int) candidate[1]);
        }
        return ids;
      }

      @Override
      public boolean validates(int id, boolean takeMode) {
        return unit.selection()
            .validate(
                object(id).getTargetView(),
                takeMode ? ReferenceValidator.MODE_TAKE : ReferenceValidator.MODE_RECHECK);
      }

      @Override
      public int x(int id) {
        return object(id).getView().getX();
      }

      @Override
      public int radius(int id) {
        return object(id).getView().getCollisionRadius();
      }

      @Override
      public int x() {
        return getView().getX();
      }

      @Override
      public int radius() {
        return getView().getCollisionRadius();
      }

      @Override
      public int squaredDistance(int id) {
        GridEntity view = object(id).getView();
        return FixedMath.squaredDistance(
            view.getX(), view.getY(), getView().getX(), getView().getY());
      }

      @Override
      public int reference() {
        TargetView reference = unit.targeting().getReference();
        return reference == null ? MusketeerSnipe.NONE : reference.id();
      }

      @Override
      public boolean inRowReach(int id) {
        int reach = getData().range() + getData().collisionRadius();
        return RangeTest.rangeTest(
            object(id).getTargetView(), getView().getX(), getView().getY(), reach, 0, false);
      }

      @Override
      public void take(int id) {
        SelectionChain selection = unit.selection();
        ReferenceSetter.setReference(
            unit.targeting(),
            object(id).getTargetView(),
            false,
            false,
            false,
            selection,
            selection.getOutcome());
      }

      @Override
      public void dropReference() {
        TargetingState t = unit.targeting();
        t.setReference(null);
        t.setKeptByPendingDamageCheck(false);
      }

      @Override
      public void raiseLockTarget() {
        CharacterEntity.this.raiseLockTarget();
      }

      private WorldEntity object(int id) {
        return (WorldEntity) world.liveObject(id);
      }
    };
  }

  /**
   * What a Goblin Hut's life state on the character asks of the battle: the object query around it
   * testing buildings by their squares, the live list by id, where objects stand and their radii,
   * its own validator, its targeting component, its spawn speed, the actions it schedules on itself
   * and the children it makes.
   */
  @Override
  public GoblinHutLife goblinHutLife() {
    return new GoblinHutLife() {
      @Override
      public int ownerX() {
        return getView().getX();
      }

      @Override
      public int ownerY() {
        return getView().getY();
      }

      @Override
      public int reach() {
        return getData().collisionRadius() + getData().range();
      }

      @Override
      public List<Integer> query(int radius, GameObjectFilter filter) {
        List<Integer> ids = new ArrayList<>();
        for (WorldEntity entity : world.shapeQuery(CharacterEntity.this, radius, filter)) {
          ids.add(entity.getId());
        }
        return ids;
      }

      @Override
      public boolean live(int id) {
        return world.liveObject(id) instanceof WorldEntity;
      }

      @Override
      public int x(int id) {
        return object(id).getView().getX();
      }

      @Override
      public int y(int id) {
        return object(id).getView().getY();
      }

      @Override
      public int radius(int id) {
        return object(id).getView().getCollisionRadius();
      }

      @Override
      public boolean valid(int id) {
        return ReferenceValidator.sharedValidate(
            unit.targeting(),
            object(id).getTargetView(),
            false,
            getData().targetOnlyBuildings(),
            false,
            false,
            world.getValidatorQueries());
      }

      @Override
      public boolean active() {
        return isActive(TARGETING_SLOT);
      }

      @Override
      public int spawnSpeed(int stepMs) {
        return getBuffs().spawnSpeed(stepMs);
      }

      @Override
      public void schedule(BattleAction action) {
        if (action != null) {
          actionHolder().schedule(action, ActionHolder.OWN_DELAY, false, actionHolder());
        }
      }

      @Override
      public int arenaWidth() {
        return world.getGrid().getWidth();
      }

      @Override
      public int arenaHeight() {
        return world.getGrid().getHeight();
      }

      @Override
      public int[] relocated(int x, int y) {
        int packed =
            Relocation.relocate(
                world.getGrid().getWidth(),
                world.getGrid().getHeight(),
                x,
                y,
                -1,
                world.getGrid()::water);
        return new int[] {Relocation.unpackX(packed), Relocation.unpackY(packed)};
      }

      @Override
      public void spawn(String row, int x, int y) {
        world.getSpawns().spawnOne(CharacterEntity.this, row, x, y);
      }

      @Override
      public void log(GoblinHutLifeState.Event event) {
        world.getEvents().goblinHutLogged(CharacterEntity.this, event);
      }

      private WorldEntity object(int id) {
        return (WorldEntity) world.liveObject(id);
      }
    };
  }

  /**
   * The targeting visit's turn toward the reference: the facing becomes the vector from the unit to
   * it, scaled to 256; a reference on the unit's own spot leaves the zero vector. A turn toward no
   * reference changes nothing, and is refused for a character running a target indicator attack,
   * whose shot reads the facing and where that turn is not established.
   */
  private void turnToward(TargetView reference) {
    if (reference == null) {
      for (ActionInstance instance : actionHolder().running()) {
        if (instance.getAction() instanceof TargetIndicatorAttack) {
          throw new UnsupportedOperationException(
              name() + " turns toward no reference with a target indicator attack, not modelled");
        }
      }
      return;
    }
    int[] vector = {reference.x() - getView().getX(), reference.y() - getView().getY()};
    FixedMath.normalize(vector, FACING_LENGTH);
    getView().setDirX(vector[0]);
    getView().setDirY(vector[1]);
  }

  /**
   * What the evolved Rage Barbarian's ghost wait asks of the battle about the unit: whether its row
   * sets NO_DAMAGE, its spawned-child immunity renewed, and its buff instances.
   */
  @Override
  public LumberjackGhostWait.Host lumberjackGhostHost(LumberjackGhostWait action) {
    return new LumberjackGhostWait.Host() {
      @Override
      public String name() {
        return CharacterEntity.this.name();
      }

      @Override
      public boolean rowSetsNoDamage() {
        return (getData().gameTagsToSet() & getView().getFlagBits().noDamage()) != 0;
      }

      @Override
      public void renewSpawnImmunity() {
        startSpawnImmunity();
      }

      @Override
      public int firstRemainingMs(String buff) {
        for (BuffInstance instance : getBuffs().items()) {
          if (instance.getBuff().name().equals(buff)) {
            return instance.getRemaining();
          }
        }
        return -1;
      }

      @Override
      public boolean carries(String buff) {
        return getBuffs().carries(buff);
      }
    };
  }

  /**
   * What the evolved Royal Ghost's run asks of the battle about the unit: its invisibility, its
   * reference, where things stand, and the areas it makes. Refused: a clone, whose clone byte the
   * areas would copy, and a tower.
   */
  @Override
  public GhostEvo.Host ghostEvoHost(GhostEvo action) {
    if (isClone()) {
      throw new UnsupportedOperationException(
          name() + " is a clone running " + action.name() + ", which is not modelled");
    }
    CharacterEntity ghost = this;
    return new GhostEvo.Host() {
      @Override
      public void started(int phase) {
        world.getEvents().ghostEvoStarted(ghost, action.name(), phase);
      }

      @Override
      public boolean invisible() {
        return getBuffs().invisibleCount() > 0;
      }

      @Override
      public BattleEntity reference() {
        TargetView reference = getTargeting().getReference();
        return reference == null ? null : world.entityOf(reference.getEntity());
      }

      @Override
      public int x(BattleEntity entity) {
        return ((WorldEntity) entity).getView().getX();
      }

      @Override
      public int y(BattleEntity entity) {
        return ((WorldEntity) entity).getView().getY();
      }

      @Override
      public int x() {
        return getView().getX();
      }

      @Override
      public int y() {
        return getView().getY();
      }

      @Override
      public ActionHolder makeArea(String row, int x, int y, BattleEntity target) {
        return world.ghostArea(ghost, row, x, y, (WorldEntity) target).actionHolder();
      }

      @Override
      public void summoned(BattleEntity reference, int x, int y, int countdownMs) {
        world.getEvents().ghostSummoned(ghost, (WorldEntity) reference, x, y, countdownMs);
      }
    };
  }

  /**
   * Takes the reference a summon area hands the unit as it is made: through the validator's take
   * mode and, accepted, the setter, for an object still alive; nothing for one that is not.
   *
   * @param reference the reference handed over, or null for none
   */
  void takeSummonReference(WorldEntity reference) {
    if (reference == null || !HitPoints.alive(reference.getHitPoints())) {
      return;
    }
    SelectionChain selection = unit.selection();
    if (!selection.validate(reference.getTargetView(), ReferenceValidator.MODE_TAKE)) {
      return;
    }
    ReferenceSetter.setReference(
        unit.targeting(),
        reference.getTargetView(),
        false,
        false,
        false,
        selection,
        selection.getOutcome());
  }

  /**
   * The reveal a summon's maker runs as it is made: the combat gate, as the state visit's tail runs
   * it, for a row that does not hide before its first hit.
   */
  void summonReveal() {
    combatGate(isActive(TARGETING_SLOT) && !deploying() && !waiting(), setter::prepareRoute);
  }

  /** The hit step a snipe asks the character's buffs to scale, which a stun scales to 0. */
  private static final int SNIPE_HIT_STEP = 100;

  /** The step a counter scales by the character's hit speed, which below 1 means a stun. */
  private static final int COUNTER_SCALE_STEP_MS = 50;

  /**
   * What a counter's run on the character asks as a hit reaches it, the gates in the game's order:
   * the source must be a character, a building or a tower (a projectile or an area effect is never
   * countered: no row counters projectiles); one the included filter passes, asked for the
   * character's team, skips the next two tests; else one in the air is countered only under
   * CounterFlying, and one whose row's Range is beyond the threshold never. Then the character must
   * not carry the no-attack tag, must have its targeting on or be deploying under DeployActive, and
   * its hit speed must scale a step to at least 1. A counter clears the attack in progress on its
   * targeting and raises the no-pushback tag in the one-step word.
   */
  @Override
  public Counter.Host counterHost(Counter action) {
    return new Counter.Host() {
      @Override
      public ActionHolder counterTarget(Counter.Columns columns, SpawnHost source) {
        return counterTargetOf(action, columns, source);
      }

      /** Built afresh for the source: its expressions read the source, whose holder runs it. */
      @Override
      public BattleAction builtForSource(BattleAction instigatorAction, SpawnHost source) {
        return world
            .getActions()
            .build(instigatorAction.name(), world.binding((WorldEntity) source));
      }
    };
  }

  /** The counter host's answer for a hit from a source: see {@link Counter.Host#counterTarget}. */
  private ActionHolder counterTargetOf(Counter action, Counter.Columns columns, SpawnHost source) {
    if (!(source instanceof WorldEntity attacker)) {
      return null;
    }
    GameObjectFilter included = columns.includedFilter();
    if (included == null || !included.matches(attacker.filterSubject(), side() & 1, name())) {
      if (!columns.counterFlying() && attacker.layerAir()) {
        return null;
      }
      if (attacker.getData().range() > columns.attackerRangeThreshold()) {
        return null;
      }
    }
    GridEntity view = getView();
    if ((view.getFlags() & view.getFlagBits().noAttack()) != 0) {
      return null;
    }
    if (!isActive(TARGETING_SLOT)
        && !(view.getState() == GridEntityState.DEPLOYING && columns.deployActive())) {
      return null;
    }
    if (getBuffs().hitSpeed(COUNTER_SCALE_STEP_MS) < 1) {
      return null;
    }
    // The attacker's buff on damage is applied as its hit is dealt, before the drain counters
    // the hit, where the game applies it only to a hit the entry lets through.
    if (attacker.getData().mayBuffOnDamage()) {
      throw new UnsupportedOperationException(
          action.name()
              + " counters a hit of "
              + attacker.name()
              + ", whose BuffOnDamage on a countered hit is not modelled");
    }
    getTargeting().clearAttack();
    view.setPendingFlags(view.getPendingFlags() | view.getFlagBits().noPushback());
    return attacker.actionHolder();
  }

  /** The movement gate and self-lock for the client 17 return warp. */
  @Override
  public MegaMinionHeroAbility.ReturnHost megaMinionReturnHost() {
    return new MegaMinionHeroAbility.ReturnHost() {
      @Override
      public int id() {
        return getId();
      }

      @Override
      public TargetLocks locks() {
        return world.locks();
      }

      @Override
      public boolean movementAllowed() {
        // Client 17 requires an active movement component, positive
        // buff-scaled movement speed, neither NO_MOVE nor NO_MOVE_ALLOW_ATTRACT.
        return component(MOVEMENT_SLOT) != null
            && isActive(MOVEMENT_SLOT)
            && getBuffs().speed(100) > 0
            && (getView().getFlags()
                    & (getView().getFlagBits().noMove()
                        | getView().getFlagBits().noMoveAllowAttract()))
                == 0;
      }
    };
  }

  @Override
  public BossBanditAbility.Host bossBanditHost(BossBanditAbility action) {
    return new BossBanditAbility.Host() {
      @Override
      public int tick() {
        return world.tick();
      }

      @Override
      public int id() {
        return getId();
      }

      @Override
      public TargetLocks locks() {
        return world.locks();
      }

      @Override
      public int state() {
        return getView().getState();
      }

      @Override
      public void started(
          BossBanditAbility row, int phase, int warpTick, int lockTick, List<Boolean> requests) {
        world
            .getEvents()
            .bossBanditAbilityStarted(
                CharacterEntity.this, row, phase, warpTick, lockTick, requests);
      }

      @Override
      public void stepped(boolean locked, int releaseMs, List<String> calls) {
        world.getEvents().bossBanditAbilityStepped(CharacterEntity.this, locked, releaseMs, calls);
      }
    };
  }

  /**
   * The ready action on the character: with ForceCooldown, the champion slot of its side's king
   * that follows it, a clone followed by none, restarts its cooldown at the full cooldown; nothing
   * without such a slot.
   */
  @Override
  public void readyChampionAbility(ReadyChampionAbility action) {
    ChampionController slot = followingSlot();
    if (slot != null && action.isForceCooldown()) {
      slot.forceCooldown();
    }
  }

  /**
   * What a mark's run, or its hand-over's, on the character asks of the battle: the objects its
   * resolver's filter lets through, the character's position, the cooldown of the champion slot
   * that follows the character, its state, whether its ability is pending and the steps left before
   * its ability's effect fires.
   */
  @Override
  public SetIndicatorOnTarget.Host markHost(BattleAction action) {
    return new SetIndicatorOnTarget.Host() {
      @Override
      public List<SetIndicatorOnTarget.Candidate> candidates(GameObjectFilter filter) {
        List<SetIndicatorOnTarget.Candidate> out = new ArrayList<>();
        for (WorldEntity entity :
            world.resolverCandidates(filter, side() & 1, getData().name(), action.name())) {
          out.add(new MarkCandidate(entity, action.name()));
        }
        return out;
      }

      @Override
      public int x() {
        return getView().getX();
      }

      @Override
      public int y() {
        return getView().getY();
      }

      @Override
      public int abilityCooldownMs() {
        return world.championCooldownMs(CharacterEntity.this);
      }

      @Override
      public int state() {
        return getView().getState();
      }

      @Override
      public boolean abilityPending() {
        return CharacterEntity.this.abilityPending();
      }

      @Override
      public int abilityWarningCountdown() {
        return CharacterEntity.this.abilityWarningCountdown();
      }
    };
  }

  /**
   * What an action that runs another on what its resolver finds asks of the character: its team and
   * row for the filter, its position, the heading it faces, and the binding and the holder of a row
   * scheduled on itself. The rest the world answers (see {@link WorldResolvedObjectsHost}).
   */
  @Override
  public RunOnResolvedObjects.Host resolvedObjectsHost(BattleAction action) {
    return new WorldResolvedObjectsHost(world, action, this) {
      @Override
      int team() {
        return side() & 1;
      }

      @Override
      String rowName() {
        return getData().name();
      }

      // A Cone turns with the heading the character faces, as a ring spawn's angle shift does.
      @Override
      int heading() {
        return FixedMath.angleOfVector(getView().getDirX(), getView().getDirY());
      }

      @Override
      public int x() {
        return getView().getX();
      }

      @Override
      public int y() {
        return getView().getY();
      }

      @Override
      ActionBinding ownerBinding() {
        return world.binding(CharacterEntity.this);
      }

      @Override
      ActionHolder ownerHolder() {
        return actionHolder();
      }
    };
  }

  /**
   * Schedules a row on each rider of the character, in the order it made them, each built for its
   * rider, with the given cause and no context.
   */
  @Override
  public void runOnAttached(BattleAction action, String actionToRun, ActionHolder instigator) {
    for (CharacterEntity rider : List.copyOf(riders)) {
      BattleAction built = world.getActions().build(actionToRun, world.binding(rider));
      rider.actionHolder().schedule(built, ActionHolder.OWN_DELAY, false, instigator);
    }
  }

  @Override
  public void warp(WarpCharacter action, int phase) {
    world.getSpawns().warp(this, action, phase);
  }

  /**
   * Builds and starts the flying warp a hand-over launches on the character: the warp's row built
   * for it, which must be a flying warp, its run given the target the mark gave the hand-over and
   * that target's last recorded position.
   */
  @Override
  public ActionInstance launchWarp(
      BattleAction handOver,
      String warpRow,
      SetIndicatorOnTarget.Candidate target,
      int lastX,
      int lastY) {
    if (warpRow == null) {
      throw new UnsupportedOperationException(
          handOver.name() + " is re-triggered with no warp to launch, not modelled");
    }
    BattleAction built = world.getActions().build(warpRow, world.binding(this));
    if (!(built instanceof WarpCharacter warp) || warp.getFlight() == null) {
      throw new UnsupportedOperationException(
          handOver.name() + " launches " + warpRow + ", which is not a flying warp, not modelled");
    }
    WorldEntity entity = null;
    if (target != null) {
      if (!(target instanceof MarkCandidate candidate)) {
        throw new UnsupportedOperationException(
            handOver.name() + " launches " + warpRow + " at an object not in the battle");
      }
      entity = candidate.entity();
    }
    return new WarpRun(warp, this, entity, lastX, lastY);
  }

  /** Raises a flying warp's step tags for one step. */
  void raiseWarpTags(long tags) {
    getView().setPendingFlags(getView().getPendingFlags() | tags);
  }

  /**
   * Moves the character to a warp's landing in one write, as a warp's perform does: no route, no
   * displacement pass.
   */
  void warpTo(int x, int y) {
    getView().setX(x);
    getView().setY(y);
  }

  /** Empties the route and clears its route-leads-away bit, as a warp and a landing knock do. */
  void resetRoute() {
    MovementState movement = unit.movement();
    if (movement == null) {
      return;
    }
    movement.getRoute().clear();
    movement.setRouteLeadsAway(0);
  }

  /** Drops the reference and its pending-damage keep byte, as a warp's target reset does. */
  void resetTargetAfterWarp() {
    unit.targeting().setReference(null);
    unit.targeting().setKeptByPendingDamageCheck(false);
  }

  /** Starts a capture on the character, as the evolved Goblin Cage holds what it catches. */
  @Override
  public ActionInstance captureCharacter(CaptureCharacter action, int phase) {
    world.getEvents().captureStarted(this, action.name(), phase);
    return new CaptureRun(action, captureHost());
  }

  /**
   * What a capture on the character asks of it: it claims only while its targeting component is on,
   * which a deploy or a stun switches off; it queries around its point and is asked its own side by
   * the filter; its hit timer steps at its hit speed; each hit is its damage per hit at its level
   * and rarity through the damage entry, the character the attacker, passing a hidden unit; a
   * completed drag raises HAS_CAPTURE in its tag word for one step; the capture buff, as the
   * evolved Goblin Cage's row gives it, goes on each capture with the character its parent and
   * source at its level and side, as on a projectile.
   */
  private CaptureHost captureHost() {
    CharacterEntity owner = this;
    return new CaptureHost() {
      @Override
      public BattleEntity owner() {
        return owner;
      }

      @Override
      public int id() {
        return getId();
      }

      @Override
      public String name() {
        return owner.name();
      }

      @Override
      public int x() {
        return getView().getX();
      }

      @Override
      public int y() {
        return getView().getY();
      }

      @Override
      public BattleWorld world() {
        return world;
      }

      @Override
      public ActionHolder actionHolder() {
        return owner.actionHolder();
      }

      // The component is off while the character deploys or waits to, as the combat gate has it.
      @Override
      public boolean claims() {
        return isActive(TARGETING_SLOT) && !deploying() && !waiting();
      }

      @Override
      public List<WorldEntity> query(int radius, GameObjectFilter filter) {
        return world.objectQuery(owner, radius, filter);
      }

      @Override
      public boolean passes(WorldEntity unit, GameObjectFilter filter) {
        return filter.matches(unit.filterSubject(), side() & 1, getData().name());
      }

      @Override
      public void buff(WorldEntity unit, String buff, int timeMs) {
        world.captureBuff(owner, unit, buff, timeMs);
      }

      @Override
      public void scheduleOnOwner(WorldEntity cause, String action) {
        owner
            .actionHolder()
            .schedule(
                world.getActions().build(action, world.binding(owner)),
                ActionHolder.OWN_DELAY,
                false,
                cause.actionHolder());
      }

      @Override
      public void hasCapture() {
        getView()
            .setPendingFlags(getView().getPendingFlags() | getView().getFlagBits().hasCapture());
      }

      @Override
      public int hitStep(int stepMs) {
        return getBuffs().hitSpeed(stepMs);
      }

      @Override
      public void hit(WorldEntity unit, int damagePerHit) {
        int damage =
            LevelScaling.scale(
                ScalingGlobals.standard(),
                damagePerHit,
                packedLevel(),
                ScalingMode.CARD_DAMAGE,
                getData().rarity());
        world.getHits().captureHit(owner, unit, damage);
      }
    };
  }

  /**
   * What a shape selector's run on the character asks of it, as the Giant hero form's slap selector
   * runs on itself: the circle around its point that tests buildings by their squares, its own tag
   * word, side and point, and the action it schedules on itself with the cause and the context the
   * run hands it. The rest of the run's asks the world answers (see {@link
   * WorldShapeSelectorHost}).
   */
  @Override
  public ShapeSelectorHost shapeSelectorHost() {
    return new WorldShapeSelectorHost(world) {
      @Override
      List<WorldEntity> around(int radius, GameObjectFilter filter) {
        return world.shapeQuery(CharacterEntity.this, radius, filter);
      }

      @Override
      public long ownerTags() {
        return getView().getFlags();
      }

      @Override
      public int ownerSide() {
        return side();
      }

      @Override
      public int ownerX() {
        return getView().getX();
      }

      @Override
      public int ownerY() {
        return getView().getY();
      }

      @Override
      public void scheduleOnOwner(String action, ActionHolder cause, ActionContext context) {
        BattleAction built = world.getActions().build(action, world.binding(CharacterEntity.this));
        actionHolder().schedule(built, ActionHolder.OWN_DELAY, false, cause, context);
      }
    };
  }

  /**
   * What a target indicator attack's run on the character asks of the battle: its targeting
   * component, its hit speed, its flags, its point, row radius and facing, the object query around
   * it testing buildings by their squares, the live list by id, where objects stand, their radii
   * and const-priority offsets, the signals and projectiles it makes, and the actions it schedules
   * on itself. A clone runs it as any unit does: its signal and its projectile take its clone mark
   * (see {@link BattleWorld#indicate} and {@link BattleWorld#launchAtSignal}).
   */
  @Override
  public TargetIndicatorHost targetIndicatorHost() {
    return new TargetIndicatorHost() {
      @Override
      public int timeStep(int stepMs) {
        return getBuffs().hitSpeed(stepMs);
      }

      // The component is off while the character deploys or waits to, as the combat gate has it.
      @Override
      public boolean active() {
        return isActive(TARGETING_SLOT) && !deploying() && !waiting();
      }

      @Override
      public boolean noAttack() {
        return (getView().getFlags() & getView().getFlagBits().noAttack()) != 0;
      }

      @Override
      public int ownerX() {
        return getView().getX();
      }

      @Override
      public int ownerY() {
        return getView().getY();
      }

      @Override
      public int ownerRadius() {
        return getData().collisionRadius();
      }

      @Override
      public int[] facing() {
        return new int[] {getView().getDirX(), getView().getDirY()};
      }

      @Override
      public List<Integer> query(int radius, GameObjectFilter filter) {
        List<Integer> ids = new ArrayList<>();
        for (WorldEntity entity : world.shapeQuery(CharacterEntity.this, radius, filter)) {
          ids.add(entity.getId());
        }
        return ids;
      }

      @Override
      public boolean live(int id) {
        return world.liveObject(id) != null;
      }

      @Override
      public int x(int id) {
        return object(id).getView().getX();
      }

      @Override
      public int y(int id) {
        return object(id).getView().getY();
      }

      @Override
      public int radius(int id) {
        return object(id).getView().getCollisionRadius();
      }

      @Override
      public int priority(int id) {
        return object(id).getView().getSquaredDistanceReduction();
      }

      @Override
      public int signal(String row, int targetId) {
        WorldEntity target = object(targetId);
        AreaEffectEntity signal = world.indicate(CharacterEntity.this, row, target);
        log(
            new TargetIndicatorAttack.Signalled(
                targetId, signal.getId(), signal.getX(), signal.getY(), signal.getPackedLevel()));
        return signal.getId();
      }

      @Override
      public int launch(String projectile, int signalId, int x, int y, int z) {
        AreaEffectEntity signal = (AreaEffectEntity) world.liveObject(signalId);
        ProjectileEntity launched =
            world.launchAtSignal(CharacterEntity.this, projectile, signal, x, y, z);
        log(
            new TargetIndicatorAttack.Shot(
                launched.getId(),
                signalId,
                launched.getX(),
                launched.getY(),
                launched.getZ(),
                launched.getAimX(),
                launched.getAimY(),
                launched.getPackedLevel(),
                getView().getDirX(),
                getView().getDirY()));
        return launched.getId();
      }

      @Override
      public void endSignal(int signalId) {
        ((AreaEffectEntity) world.liveObject(signalId)).end();
        log(new TargetIndicatorAttack.SignalEnded(signalId));
      }

      @Override
      public void schedule(BattleAction action, int instigatorId) {
        // The signal and the projectile are still waiting to be admitted as they cause it.
        BattleEntity cause = world.liveOrQueued(instigatorId);
        ActionHolder instigator =
            cause instanceof ProjectileEntity projectile
                ? projectile.actionHolder()
                : ((AreaEffectEntity) cause).actionHolder();
        actionHolder().schedule(action, ActionHolder.OWN_DELAY, false, instigator);
      }

      @Override
      public void log(TargetIndicatorAttack.Event event) {
        world.getEvents().targetIndicatorLogged(CharacterEntity.this, event);
      }

      private WorldEntity object(int id) {
        return (WorldEntity) world.liveObject(id);
      }
    };
  }

  /**
   * What a chain projectile attack's run on the character asks of the battle: its point, height and
   * row radius, its tag word and targeting component, its hit speed, the live list by id, where
   * objects stand and what a projectile flies to, the centre query around a point, the objects'
   * const-priority offsets, the hops it launches and the notice to its listening actions. Refused:
   * a clone, whose clone byte the hops would copy.
   */
  @Override
  public ChainAttackHost chainAttackHost() {
    if (isClone()) {
      throw new UnsupportedOperationException(
          name() + " is a clone running a chain projectile attack, which is not modelled");
    }
    return new ChainAttackHost() {
      @Override
      public int ownerX() {
        return getView().getX();
      }

      @Override
      public int ownerY() {
        return getView().getY();
      }

      @Override
      public int ownerZ() {
        return getView().getZ();
      }

      @Override
      public int ownerRadius() {
        return getData().collisionRadius();
      }

      @Override
      public boolean attackingOrNoAttack() {
        return (getView().getFlags()
                & (getView().getFlagBits().attacking() | getView().getFlagBits().noAttack()))
            != 0;
      }

      @Override
      public boolean targetingOn() {
        return isActive(TARGETING_SLOT);
      }

      @Override
      public int timeStep(int stepMs) {
        return getBuffs().hitSpeed(stepMs);
      }

      @Override
      public boolean live(int id) {
        return world.liveObject(id) != null;
      }

      @Override
      public int x(int id) {
        return object(id).getView().getX();
      }

      @Override
      public int y(int id) {
        return object(id).getView().getY();
      }

      @Override
      public int z(int id) {
        return object(id).getView().getZ();
      }

      @Override
      public int[] projectileAim(int id) {
        ProjectileEntity projectile = (ProjectileEntity) world.liveObject(id);
        WorldEntity target = projectile.getTarget();
        if (target != null && projectile.getData().homing()) {
          GridEntity view = target.getView();
          return new int[] {view.getX(), view.getY(), view.getZ()};
        }
        return new int[] {projectile.getAimX(), projectile.getAimY(), projectile.getAimZ()};
      }

      @Override
      public List<Integer> centreQuery(int x, int y, int radius, GameObjectFilter filter) {
        List<Integer> ids = new ArrayList<>();
        for (WorldEntity entity : world.centreQuery(CharacterEntity.this, x, y, radius, filter)) {
          ids.add(entity.getId());
        }
        return ids;
      }

      @Override
      public int priority(int id) {
        return object(id).getView().getSquaredDistanceReduction();
      }

      @Override
      public int launchFromOwner(String projectile, int targetId) {
        ProjectileData data = world.getRecords().projectile(projectile);
        return world.launchChainHop(CharacterEntity.this, data, object(targetId)).getId();
      }

      @Override
      public int launchFrom(String projectile, int targetId, int x, int y, int z) {
        ProjectileData data = world.getRecords().projectile(projectile);
        return world.launchChainHop(CharacterEntity.this, data, object(targetId), x, y, z).getId();
      }

      @Override
      public void attackEnded() {
        actionHolder().attackEnded();
      }

      private WorldEntity object(int id) {
        return (WorldEntity) world.liveObject(id);
      }
    };
  }

  /**
   * What a net attack's run on the character asks of the battle: its tag word, hit speed and
   * targeting component with its load and attack time, its point and row radius, the object query
   * around it testing buildings by their squares, where objects stand, the target locks, the nets
   * it launches and the actions it schedules on itself. Refused: a clone, whose clone byte the net
   * would copy.
   */
  @Override
  public NetAttackHost netAttackHost() {
    if (isClone()) {
      throw new UnsupportedOperationException(
          name() + " is a clone running a net attack, which is not modelled");
    }
    return new NetAttackHost() {
      @Override
      public boolean noAttack() {
        return (getView().getFlags() & getView().getFlagBits().noAttack()) != 0;
      }

      @Override
      public int timeStep(int stepMs) {
        return getBuffs().hitSpeed(stepMs);
      }

      // The component is off while the character deploys or waits to, as the combat gate has it.
      @Override
      public boolean targetingOn() {
        return isActive(TARGETING_SLOT) && !deploying() && !waiting();
      }

      @Override
      public int loadedMs() {
        return getData().loadTimeMs() - getTargeting().getLoadTimerMs();
      }

      @Override
      public int hitSpeedMs() {
        return getData().hitSpeedMs();
      }

      @Override
      public int attackTimeMs() {
        return getTargeting().getAttackTimerMs();
      }

      @Override
      public int ownerX() {
        return getView().getX();
      }

      @Override
      public int ownerY() {
        return getView().getY();
      }

      @Override
      public int ownerRadius() {
        return getData().collisionRadius();
      }

      @Override
      public List<Integer> query(int radius, GameObjectFilter filter) {
        List<Integer> ids = new ArrayList<>();
        for (WorldEntity entity : world.shapeQuery(CharacterEntity.this, radius, filter)) {
          ids.add(entity.getId());
        }
        return ids;
      }

      @Override
      public int x(int id) {
        return object(id).getView().getX();
      }

      @Override
      public int y(int id) {
        return object(id).getView().getY();
      }

      @Override
      public boolean heldByOther(int id, int channel) {
        return world.lockHeldByOther(getId(), id, channel);
      }

      @Override
      public int launch(String projectile, int targetId, int x, int y, int z) {
        ProjectileData data = world.getRecords().projectile(projectile);
        return world.launchChainHop(CharacterEntity.this, data, object(targetId), x, y, z).getId();
      }

      @Override
      public void schedule(BattleAction action) {
        actionHolder().schedule(action, ActionHolder.OWN_DELAY, false, actionHolder());
      }

      private WorldEntity object(int id) {
        return (WorldEntity) world.liveObject(id);
      }
    };
  }

  @Override
  protected boolean keepsTargetWhileCasting() {
    return getData().ability() != null && getData().ability().keepCurrentTarget();
  }

  /**
   * The spawner block of the state visit, for a row with a spawn character, a building's or a
   * walking unit's alike: from the end of its deploy, each visit that reaches the block - walking,
   * attacking or pushed - takes half the spawn rate - 50 ms without a buff, none under a stun - off
   * its timer, and at 0 or below it fires: one child for a row with an interval, the whole wave at
   * once at the row's spawn radius for one without. The next firing is the interval away within a
   * wave, or the pause away once the wave is made, and never less than 1 ms; a timer that went
   * below 0 carries.
   */
  /**
   * The elixir block of an elixir collector's state visit: its timer gains half the spawn step a
   * visit from the end of its deploy, and once it reaches the row's generation time the collector
   * pays its king the row's amount - but only while that amount and the king's whole elixir come to
   * no more than MAX_MANA. Otherwise the timer is held at the generation time and it tries again
   * the next visit. A payout takes the generation time off the timer.
   */
  private void collectElixir() {
    UnitData data = getData();
    if (data.manaCollectAmount() <= 0) {
      return;
    }
    KingElixir kings = world.getKingElixir();
    if (kings == null) {
      throw new UnsupportedOperationException(
          name() + " collects elixir outside a match, where no king holds any");
    }
    int period = data.manaGenerateTimeMs();
    collectorTimerMs += getBuffs().spawnRate() / 2;
    if (collectorTimerMs < period) {
      return;
    }
    int amount = data.manaCollectAmount();
    if (amount + kings.wholeElixir(side()) > kings.maxMana()) {
      collectorTimerMs = Math.min(collectorTimerMs, period);
      return;
    }
    collectorTimerMs -= period;
    kings.add(side(), amount * KingElixir.SCALE);
    world.getEvents().elixirCollected(this, amount);
  }

  /**
   * The spawner block of the state visit. A limited spawner whose firings are spent and whose row
   * destroys it at its limit asks to leave: the tick's closing cleanup removes it, with no death
   * slot and no death handler. Then a spawner fires while it has firings left, or, with no limit,
   * whenever it has a time between its firings; its timer runs only then. Each firing of a limited
   * spawner takes one from what it has left.
   */
  private void spawner() {
    UnitData data = getData();
    int interval = data.spawnIntervalMs();
    int pause = data.spawnPauseTimeMs();
    int limit = data.spawnLimit();
    if (limit >= 1 && spawnsLeft <= 0 && data.destroyAtLimit() && !destroyedAtLimit) {
      destroyedAtLimit = true;
      world.getEvents().destroyedAtLimit(this);
    }
    boolean due = spawnsLeft > 0 ? interval + pause >= 1 : limit <= 0 && interval + pause > 0;
    if (data.spawnCharacter() == null || !due) {
      return;
    }
    // A spawner under NO_SUMMON holds its timer; a firing already due still fires.
    if ((getView().getFlags() & getView().getFlagBits().noSummon()) == 0) {
      spawnTimer -= getBuffs().spawnRate() / 2;
    }
    if (spawnTimer > 0) {
      return;
    }
    int number = data.spawnNumber();
    int count = interval != 0 ? 1 : number;
    int radius = interval != 0 ? 0 : data.spawnRadius();
    String row = spawnRow(data);
    world.getSpawns().liveSpawn(this, row, count, radius);
    if (limit >= 1) {
      spawnsLeft--;
    }
    spawnWaveMade += count;
    int next;
    if (spawnWaveMade < number) {
      next = interval;
    } else {
      // A complete wave hands the turn to the next row set, back to the first after the last.
      spawnWaveMade = 0;
      int rows = 1 + (data.spawnCharacter2() != null ? 1 : 0);
      rows += data.spawnCharacter3() != null ? 1 : 0;
      spawnRowTurn = (spawnRowTurn + 1) % rows;
      next = pause;
    }
    spawnTimer = spawnTimer + next > 1 ? spawnTimer + next : 1;
    world.getEvents().spawnerFired(this, row, count, radius, spawnTimer, spawnWaveMade);
  }

  /** The row the spawner's current wave makes, by its turn. */
  private String spawnRow(UnitData data) {
    return switch (spawnRowTurn) {
      case 1 -> data.spawnCharacter2();
      case 2 -> data.spawnCharacter3();
      default -> data.spawnCharacter();
    };
  }

  /** Chooses, keeps or drops the character's target and decides whether it attacks this tick. */
  private final class TargetingComponent implements BattleComponent {

    @Override
    public int index() {
      return TARGETING_SLOT;
    }

    @Override
    public void visit() {
      if (deploying() || waiting()) {
        return;
      }
      if (parent != null
          && (parent.getView().getFlags() & parent.getView().getFlagBits().noAttack()) != 0) {
        throw new UnsupportedOperationException(
            name() + " rides on a parent that may not attack, whose hold on its hit no run holds");
      }
      unit.targeting().setRouteLeadsAway(unit.movement().getRouteLeadsAway() != 0);
      SelectionChain selection = unit.selection();
      selection.beginTick();
      boolean loading = unit.targeting().isSpecialLoadPending();
      // The visit reads the movement component only while it is switched on. One that is off or
      // freed, as a Moving Cannon's once it breaks down into a building, is not read at all: a
      // push it was left under way, which no movement visit ends any more, holds no attack.
      TargetingVisit.targetingVisit(
          unit.targeting(),
          getView(),
          isActive(MOVEMENT_SLOT) ? unit.movement() : null,
          selection,
          selection.getOutcome());
      if (!loading && unit.targeting().isSpecialLoadPending()) {
        specialArmed();
      }
      if (selection.getOutcome().isResumeRequested()) {
        ResumeHelper.resume(
            getView(), unit.stateConfig(), stateQueries(), new ArrayList<>(), setter);
      }
    }
  }

  /**
   * The hit points' own visit, in the third component pass: first, in every state, the queued total
   * is emptied (see {@link HitQueue#emptyQueuedTotal}); then, outside the deploying, waiting and
   * spawn-pathfinding states, and while it has hit points, the lifetime decay takes its step; the
   * step that takes the last hit point is a death of its own.
   */
  private final class HitPointsComponent implements BattleComponent {

    @Override
    public int index() {
      return HIT_POINTS_SLOT;
    }

    @Override
    public void visit() {
      // The queued total is emptied first: the hits queued so far this tick no longer count
      // against the hit points when a travelling hit asks whether the queued damage kills.
      world.getHits().emptyQueuedTotal(CharacterEntity.this);
      // A shield that is up is tagged in every state and at any hit points, from the next step.
      if (getHitPoints().getShield() >= 1) {
        getView()
            .setPendingFlags(getView().getPendingFlags() | getView().getFlagBits().hasShield());
      }
      int state = getView().getState();
      if (getHitPoints().getHitPoints() < 1
          || state == GridEntityState.DEPLOYING
          || state == GridEntityState.WAITING_TO_DEPLOY
          || state == GridEntityState.SPAWN_PATHFIND) {
        return;
      }
      int before = getHitPoints().getHitPoints();
      if (decay()) {
        world.getDeaths().decayDeath(CharacterEntity.this, before);
      }
    }
  }

  /** Prepares and follows the character's route, steers it around others and applies pushes. */
  private final class MovementComponent implements BattleComponent {

    @Override
    public int index() {
      return MOVEMENT_SLOT;
    }

    /**
     * Before every movement pass, active or not: records whether the unit stands anywhere but where
     * the tick began, its position copy, which the next tick's overlay build reads for an occluder.
     */
    @Override
    public void refresh() {
      GridEntity view = getView();
      view.setMovedSinceCopy(view.getX() != view.getPrevX() || view.getY() != view.getPrevY());
    }

    @Override
    public void visit() {
      speedBudget = 0;
      // Switched off while the unit waits its turn to deploy, and from its death on.
      if (!getView().isMovementActive()) {
        return;
      }
      // A deploying unit is visited too: it asks for no route and gets no speed, so only a push
      // from another unit can move it. A rider is placed around its parent and nothing else.
      GridMovementQueries queries = movementQueries();
      if (parent != null) {
        UnitData data = getData();
        MovementVisit.movementVisit(
            unit.movement(),
            getView(),
            new AttachedParent(parent.getView(), attachAngle),
            MovementConfig.forRider(
                data.spawnAngleShift(),
                data.spawnMaxAngle(),
                data.spawnAttachMaxRotation(),
                data.flyingHeight()),
            MovementConfig.forParent(parent.getData().spawnRadius()),
            queries,
            false,
            movementChain(queries));
        return;
      }
      MovementVisit.movementVisit(
          unit.movement(),
          getView(),
          null,
          unit.movementConfig(),
          null,
          queries,
          false,
          movementChain(queries));
      speedBudget = queries.lastSpeedBudget();
      // By index: every moving unit walks this list on every step. It belongs to this visit's own
      // queries, whose movement is over, and the observers told of each relocation cannot reach
      // it.
      List<int[]> relocations = queries.relocations();
      for (int i = 0, n = relocations.size(); i < n; i++) {
        int[] r = relocations.get(i);
        world.getEvents().relocated(CharacterEntity.this, r[0], r[1], r[2], r[3]);
      }
      boolean full = unit.movement().getChargeProgress() >= MovementState.CHARGE_COMPLETE;
      if (charged && !full) {
        world.getEvents().chargeLost(CharacterEntity.this);
      }
      charged = full;
    }
  }
}
