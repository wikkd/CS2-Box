package com.reclizer.csgobox.mcshared.command;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.reclizer.csgobox.logic.PityPolicy;
import com.reclizer.csgobox.mcshared.terminal.TerminalBoxView;

import net.minecraft.network.chat.Component;

/**
 * Command-tree view over the platform {@code BoxDefinition}: the read-only
 * face that {@link CsboxCommandCore} renders for {@code /csbox info} and
 * consumes for {@code /csbox give} / {@code upgrade}. Implemented by every
 * platform BoxDefinition — record accessors satisfy most methods directly;
 * the era-specific id types surface as {@code Object} (rendered via
 * {@code toString()}) or as the {@code keyItemText} bridge.
 */
public interface CommandBoxView extends TerminalBoxView {

    /** Covariant narrowing so the core reads grade weights without casts. */
    @Override
    List<? extends CommandGradeView> grades();

    /** Localized box name ({@code Component} is era-stable). */
    Component name();

    /** Terminal boxes carry no key item. */
    boolean isTerminal();

    /** Key item id text ({@code ns:path}), or {@code minecraft:air} when keyless. */
    String keyItemText();

    /** Raw entity drop chance, 0..1 (before the {@code %.0f} percent render). */
    float dropRate();

    /** Entity id → drop chance; keys are the era id type, rendered via toString(). */
    Map<?, Float> entityDropRates();

    /** Entities able to drop this box (era id type, rendered via toString()). */
    List<?> dropEntities();

    /** v2.0.1 config flags (mirrors the {@code /csbox info} flag list). */
    boolean enabled();

    List<String> requires();

    Optional<String> icon();

    /** Raw configured discount (0..1) — not the terminal
     *  {@link TerminalBoxView#discountedPrice(int)} view. */
    float discount();

    int maxPerPlayer();

    int cooldownSeconds();

    String permission();

    /** v2.x upgrade rule ({@code config "upgrade": {target, consume}}). */
    boolean hasUpgradeRule();

    String upgradeTarget();

    int upgradeConsume();

    /** RP-09 stats readout: the optional pity (保底) policy — every platform
     *  {@code BoxDefinition} record component {@code pity} satisfies this
     *  accessor directly, no implementation code. */
    Optional<PityPolicy> pity();
}
