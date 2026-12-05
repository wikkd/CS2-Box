#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Mechanical port v26_1_2 (NeoForge 26.x) -> fabric_26_1_2 (Fabric 26.1.2).

Copies the loader-neutral source tree with a package rename plus a set of
narrow NeoForge->Fabric API text replacements. Loader-bound files (entry
point, registries, config, event classes, PIP renderers, gametest) are
EXCLUDED here and hand-adapted instead — see scripts header in
fabric_26_1_2/build.gradle and docs/PORTING-fabric.md.

Unlike the 1.21.1 port (scripts/port-fabric-1211.py) there is NO remapping
era machinery: MC 26.1+ is non-obfuscated, Fabric runs mojmap natively and
the vanilla class names in v26_1_2 port verbatim (Identifier etc.).

Run from the repo root:  python scripts/port-fabric-2612.py [--dry-run]
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "v26_1_2" / "src" / "main" / "java" / "com" / "reclizer" / "csgobox" / "v26_1_2"
DST = ROOT / "fabric_26_1_2" / "src" / "main" / "java" / "com" / "reclizer" / "csgobox" / "fabric_26_1_2"

# Hand-adapted (or intentionally dropped) files — never copied mechanically.
EXCLUDE = [
    # The One Probe — no Fabric build.
    "top/BoxItemEntityProvider.java",
    "top/CsgoBoxTopPlugin.java",
    "top/RecyclerBlockProvider.java",
    # NeoForge highlight-cancel event has no Fabric counterpart (same as
    # forge_1_18_2; the UI backdrop dimming covers the leak-through).
    "event/BlockOutlineSuppressHandler.java",
    # NeoForge panorama handler — replaced by PanoramaHideLocalPlayerMixin.
    "event/PanoramaPlayerHideHandler.java",
    # NeoForge config-screen hook — replaced by the Mod Menu entrypoint hook.
    "config/ClothConfigHook.java",
    # Rewritten by hand below the script (loader-bound):
    "CsgoBox.java",
    "crafting/ModRecipes.java",
    "event/BoxFishedEvent.java",
    "event/CsgoBus.java",
    "event/Cancellable.java",
    "event/PlayerEvent.java",
    "config/CsboxConfig.java",
    "config/CsboxClothConfigScreen.java",
    "event/ModEvents.java",
    "event/BoxOpenedEvent.java",
    "event/BoxOpeningEvent.java",
    "event/BoxEntityDropEvent.java",
    "event/TerminalBuyEvent.java",
    "event/TerminalBuyAttemptEvent.java",
    "event/ArmoryRecycleEvent.java",
    "event/ClickEvent.java",
    "event/ScreenBlurBoost.java",
    "event/LoadErrorAnnouncer.java",
    "event/DropRateEvent.java",
    "event/GradeRolledEvent.java",
    "event/PityTriggerEvent.java",
    "event/TradeUpAttemptEvent.java",
    "command/CsboxCommand.java",
    "command/EditorCommand.java",
    "item/ModItems.java",
    "item/ItemCsgoBox.java",
    "block/ModBlocks.java",
    "block/entity/ArmoryRecyclerBlockEntity.java",
    "menu/ModMenus.java",
    "sounds/ModSounds.java",
    "villager/ModVillagers.java",
    "gametest/CsgoBoxGameTests.java",
]

# Ordered text replacements. Each entry: (pattern, replacement, description).
REPLACEMENTS = [
    # Package rename (imports + package decls + FQNs).
    (r"com\.reclizer\.csgobox\.v26_1_2", "com.reclizer.csgobox.fabric_26_1_2", "package rename"),
    # --- ModList -> FabricLoader ---
    (r"ModList\.get\(\) != null && ModList\.get\(\)\.isLoaded\(", "FabricLoader.getInstance().isLoaded(", "ModList guard &&"),
    (r"ModList\.get\(\) == null \|\| !ModList\.get\(\)\.isLoaded\(", "!FabricLoader.getInstance().isLoaded(", "ModList guard || !"),
    (r"ModList\.get\(\)\.isLoaded\(", "FabricLoader.getInstance().isLoaded(", "ModList.isLoaded"),
    (r"import net\.neoforged\.fml\.ModList;", "import net.fabricmc.loader.api.FabricLoader;", "ModList import"),
    # --- FMLPaths -> FabricLoader.getConfigDir ---
    (r"net\.neoforged\.fml\.loading\.FMLPaths\.CONFIGDIR\.get\(\)",
     "net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir()", "config dir FQN"),
    (r"FMLPaths\.CONFIGDIR\.get\(\)", "FabricLoader.getInstance().getConfigDir()", "config dir"),
    (r"import net\.neoforged\.fml\.loading\.FMLPaths;", "import net.fabricmc.loader.api.FabricLoader;", "FMLPaths import"),
    # --- PacketDistributor -> Fabric networking ---
    (r"PacketDistributor\.sendToServer\(", "ClientPlayNetworking.send(", "sendToServer"),
    (r"PacketDistributor\.sendToPlayer\(", "ServerPlayNetworking.send(", "sendToPlayer"),
    (r"import net\.neoforged\.neoforge\.network\.PacketDistributor;",
     "import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;\nimport net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;",
     "PacketDistributor import"),
    # --- IPayloadContext -> FabricPayloadContext wrapper ---
    (r"import net\.neoforged\.neoforge\.network\.handling\.IPayloadContext;",
     "import com.reclizer.csgobox.fabric_26_1_2.net.FabricPayloadContext;", "payload ctx import"),
    (r"\bIPayloadContext\b", "FabricPayloadContext", "payload ctx type"),
    # --- Mod event bus posts -> CsgoBus ---
    (r"NeoForge\.EVENT_BUS\.post\(", "CsgoBus.post(", "event bus post"),
    (r"import net\.neoforged\.neoforge\.common\.NeoForge;",
     "import com.reclizer.csgobox.fabric_26_1_2.event.CsgoBus;", "NeoForge import"),
    # --- ServerLifecycleHooks -> CsgoBox.currentServer() ---
    (r"net\.neoforged\.neoforge\.server\.ServerLifecycleHooks\.getCurrentServer\(\)",
     "com.reclizer.csgobox.fabric_26_1_2.CsgoBox.currentServer()", "current server FQN"),
    (r"net\.neoforged\.fml\.ServerLifecycleHooks\.getCurrentServer\(\)",
     "com.reclizer.csgobox.fabric_26_1_2.CsgoBox.currentServer()", "current server FQN (fml)"),
    (r"ServerLifecycleHooks\.getCurrentServer\(\)", "com.reclizer.csgobox.fabric_26_1_2.CsgoBox.currentServer()", "current server"),
    (r"import net\.neoforged\.neoforge\.server\.ServerLifecycleHooks;\n?", "", "ServerLifecycleHooks import"),
    (r"import net\.neoforged\.fml\.ServerLifecycleHooks;\n?", "", "ServerLifecycleHooks import (fml)"),
]

# Imports appended after replacement (deduped); description -> import line.
EXTRA_IMPORTS = {
    "sendToServer": "import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;",
    "sendToPlayer": "import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;",
    "event bus post": "import com.reclizer.csgobox.fabric_26_1_2.event.CsgoBus;",
}


def apply_replacements(text):
    used = set()
    for pattern, repl, desc in REPLACEMENTS:
        if re.search(pattern, text):
            text = re.sub(pattern, repl, text)
            used.add(desc)
    lines = text.split("\n")
    for desc in used:
        imp = EXTRA_IMPORTS.get(desc)
        if imp and imp not in text:
            # Insert after the last import line.
            for i in range(len(lines) - 1, -1, -1):
                if lines[i].startswith("import "):
                    lines.insert(i + 1, imp)
                    break
    return "\n".join(lines)


def main():
    dry = "--dry-run" in sys.argv
    copied, replaced, skipped = 0, 0, 0
    for src_file in sorted(SRC.rglob("*.java")):
        rel = src_file.relative_to(SRC).as_posix()
        if rel in EXCLUDE:
            skipped += 1
            print(f"SKIP  {rel}  (hand-adapted)")
            continue
        out_file = DST / rel
        text = src_file.read_text(encoding="utf-8")
        new_text = apply_replacements(text)
        changed = new_text != text
        if dry:
            print(f"{'REPL ' if changed else 'COPY '} {rel}")
        else:
            out_file.parent.mkdir(parents=True, exist_ok=True)
            out_file.write_text(new_text, encoding="utf-8", newline="\n")
        if changed:
            replaced += 1
        else:
            copied += 1
    mode = "(dry-run)" if dry else ""
    print(f"\nDone {mode}: {replaced} file(s) with replacements, {copied} verbatim, {skipped} excluded.")


if __name__ == "__main__":
    main()
