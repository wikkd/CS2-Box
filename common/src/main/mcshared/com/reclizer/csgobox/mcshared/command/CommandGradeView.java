package com.reclizer.csgobox.mcshared.command;

import com.reclizer.csgobox.mcshared.terminal.TerminalGradeView;

/**
 * Command-tree view over the platform {@code GradeGroup}: the weight face
 * that {@link CsboxCommandCore} renders for {@code /csbox info}. Implemented
 * by every platform GradeGroup — the record component accessors
 * ({@code weight}) satisfy the interface directly.
 */
public interface CommandGradeView extends TerminalGradeView {

    /** Configured grade weight (record component accessor). */
    int weight();

    /** Sum of the positive item weights; a value different from
     *  {@link #items()}{@code .size()} marks the grade as weighted. */
    long positiveItemWeightSum();
}
