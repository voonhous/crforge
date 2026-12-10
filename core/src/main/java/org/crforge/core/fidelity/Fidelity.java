/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.fidelity;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares how well a class or method is known to match the standard game.
 *
 * <p>Unannotated code is a {@link FidelityStatus#GUESS}. There is no "not looked at yet" state:
 * whoever wrote the logic knew whether they had something to write it against, and code that cannot
 * point to evidence is a guess. So this annotation is only needed to record a departure from that
 * default, or to say what specifically is uncertain about a guess.
 *
 * <p>{@link FidelityStatus#TRACED} and {@link FidelityStatus#PARTIAL} require a {@link #note()} and
 * a {@link #client()}, because those are the two claims that could mislead someone into building on
 * them. {@code FidelityLedgerTest} fails the build if either is left unjustified.
 *
 * <p>A claim holds for the game client it was checked on. The battle follows one client at a time,
 * and a later client can change a rule without anything in crforge noticing: the reference battles
 * recorded on the new client catch a change only where they reach. So a claim names the client it
 * was last checked on, and the fidelity report lists the claims not yet checked on the client the
 * battle follows now ({@code GameVersions.REFERENCE_CLIENT}).
 *
 * <p>Keep the note descriptive rather than evidential. Say what is uncertain ("windup timing
 * inferred from observation"), not where the answer came from. Evidence belongs in working notes
 * outside the repository.
 *
 * <p>Applying this to a method narrows the claim to that method; the class-level status still
 * describes the class as a whole, so a {@link FidelityStatus#PARTIAL} class will usually carry
 * method-level annotations marking which parts are settled.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface Fidelity {

  /** How well this element's behaviour is known. */
  FidelityStatus status();

  /** What specifically is uncertain, or for a settled element, what it is settled against. */
  String note() default "";

  /**
   * The game client the claim was last checked on, one of {@code GameVersions.REFERENCE_CLIENTS}:
   * the client whose behaviour was traced, or whose recorded battles the note's claim was held to,
   * when the note was last written. Moving it to a newer client says the claim was checked again on
   * that client.
   */
  String client() default "";
}
