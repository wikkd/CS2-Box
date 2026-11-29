package com.reclizer.csgobox.mcshared.command;

import java.util.List;

import net.minecraft.network.chat.Component;

/**
 * Outcome of a dry-run validation ({@code /csbox validate}): the platform
 * hook wraps its {@code BoxJsonLoader.ValidateResult} into this era-neutral
 * shape, with each {@code LoadError} already rendered to a chat component
 * ({@code toChatMessage()} stays platform-side).
 */
public record ValidationReport(boolean ok, List<Component> errors) {
}
