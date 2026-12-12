package com.reclizer.csgobox.forge_26_1_2.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import com.reclizer.csgobox.mcshared.command.CommandBoxView;
import com.reclizer.csgobox.mcshared.command.CsboxCommandCore;
import com.reclizer.csgobox.mcshared.command.ValidationReport;
import com.reclizer.csgobox.forge_26_1_2.CsgoBox;
import com.reclizer.csgobox.forge_26_1_2.box.BoxItemCodec;
import com.reclizer.csgobox.forge_26_1_2.box.BoxJsonLoader;
import com.reclizer.csgobox.forge_26_1_2.box.BoxRegistry;
import com.reclizer.csgobox.forge_26_1_2.box.LoadError;
import com.reclizer.csgobox.forge_26_1_2.item.ItemCsgoBox;
import com.reclizer.csgobox.forge_26_1_2.item.ModItems;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.core.Holder;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.storage.TagValueOutput;
import com.mojang.serialization.JsonOps;
import net.minecraftforge.eventbus.api.listener.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.RegisterCommandsEvent;

/**
 * Platform shell for the shared command tree (2026-11-29 command-tree sink):
 * binds the era glue into {@link CsboxCommandCore.Hooks} once — the era text factory, the {@code sendSuccess} supplier form, the 26.x permissions check, {@code IdentifierArgument} and the record {@code ClickEvent}s —
 * and owns the whole {@code /csbox nbt look} body, whose entity/block
 * serialization slots are era-specific. All tree building and the shared
 * handlers (help / info / reload / validate / give / upgrade / nbt hand) live
 * in the core, shared byte-identical by all eight platforms via mcshared.
 */
@Mod.EventBusSubscriber(modid = CsgoBox.MODID)
public final class CsboxCommand {
    private CsboxCommand() {
    }

    // --- nbt look (era-specific; the only body kept platform-side) ---

    /** /csbox nbt look ray range — shared by the block pick and the entity
     *  ray (lang: look.no_target promises "within 6 blocks"). */
    private static final double LOOK_RANGE = 6.0D;

    private static final SimpleCommandExceptionType NBT_LOOK_NO_TARGET = new SimpleCommandExceptionType(
            Component.translatable("commands.csgobox.nbt.look.no_target")
    );
    private static final SimpleCommandExceptionType NBT_LOOK_NO_EGG = new SimpleCommandExceptionType(
            Component.translatable("commands.csgobox.nbt.look.no_egg")
    );
    private static final SimpleCommandExceptionType NBT_LOOK_NO_ITEM = new SimpleCommandExceptionType(
            Component.translatable("commands.csgobox.nbt.look.no_item")
    );

    // --- Era glue for the shared core (bound once at class load) ---

    private static final CsboxCommandCore.Hooks HOOKS = new CsboxCommandCore.Hooks() {
        @Override
        public Component text(String key, Object... args) {
            return Component.translatable(key, args);
        }

        @Override
        public Component literal(String s) {
            return Component.literal(s);
        }

        @Override
        public Component textAppended(String key, Component tail) {
            return Component.translatable(key).append(tail);
        }

        @Override
        public Component styled(Component body, String... formats) {
            MutableComponent out = (MutableComponent) body;
            for (String f : formats) {
                out = out.withStyle(format(f));
            }
            return out;
        }

        @Override
        public Component copyable(Component body, String clipboard) {
            return body.copy().withStyle(s -> s
                    .withClickEvent(new ClickEvent.CopyToClipboard(clipboard))
                    .withHoverEvent(new HoverEvent.ShowText(
                            Component.translatable("commands.csgobox.nbt.hand.click_copy"))));
        }

        @Override
        public Component copyableHover(Component body, String clipboard, Component hover) {
            return body.copy().withStyle(s -> s
                    .withClickEvent(new ClickEvent.CopyToClipboard(clipboard))
                    .withHoverEvent(new HoverEvent.ShowText(hover)));
        }

        @Override
        public Component urlLink(Component body, String url, Component hover) {
            return body.copy().withStyle(style -> style
                    .withClickEvent(new ClickEvent.OpenUrl(URI.create(url)))
                    .withHoverEvent(new HoverEvent.ShowText(hover)));
        }

        @Override
        public void success(CommandSourceStack source, Component msg, boolean actionBar) {
            source.sendSuccess(() -> msg, actionBar);
        }

        @Override
        public boolean isGameMaster(CommandSourceStack source) {
            return source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
        }

        @Override
        public String playerName(ServerPlayer player) {
            return player.getPlainTextName();
        }

        @Override
        public List<String> boxIds() {
            List<String> ids = new ArrayList<>();
            for (Identifier id : BoxRegistry.getIds()) {
                ids.add(id.toString());
            }
            return ids;
        }

        @Override
        public CommandBoxView boxView(String boxId) {
            return BoxRegistry.get(Identifier.parse(boxId));
        }

        @Override
        public ArgumentType<?> boxIdArgument() {
            return IdentifierArgument.id();
        }

        @Override
        public String boxIdFrom(CommandContext<CommandSourceStack> ctx, String name) {
            return IdentifierArgument.getId(ctx, name).toString();
        }

        @Override
        public SuggestionProvider<CommandSourceStack> boxSuggestions() {
            return (context, builder) -> {
                SharedSuggestionProvider.suggestResource(BoxRegistry.getIds(), builder);
                return builder.buildFuture();
            };
        }

        @Override
        public String itemNamespace(ItemStack stack) {
            return BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace();
        }

        @Override
        public ItemStack boxStack(String boxId, boolean terminal, int count) {
            Identifier id = Identifier.parse(boxId);
            ItemStack stack = new ItemStack(ModItems.itemForBox(id, terminal), count);
            ItemCsgoBox.setBoxId(id, stack);
            return stack;
        }

        @Override
        public String boxIdOf(ItemStack stack) {
            Identifier id = ItemCsgoBox.getBoxId(stack);
            return id == null ? null : id.toString();
        }

        @Override
        public boolean isBoxStack(ItemStack stack, String boxId) {
            if (!(stack.getItem() instanceof ItemCsgoBox)) {
                return false;
            }
            Identifier id = ItemCsgoBox.getBoxId(stack);
            return id != null && id.toString().equals(boxId);
        }

        @Override
        public Iterable<ItemStack> inventoryItems(ServerPlayer player) {
            return player.getInventory().getNonEquipmentItems();
        }

        @Override
        public JsonObject serializeItem(ItemStack stack) {
            return BoxItemCodec.serializeItemStack(stack);
        }

        @Override
        public com.google.gson.Gson codecGson() {
            return BoxItemCodec.gson();
        }

        @Override
        public int reloadConfigs() {
            BoxJsonLoader.reloadPreserving();
            CsgoBox.broadcastBoxDefinitions();
            CsgoBox.broadcastTextBlocks();
            return BoxRegistry.size();
        }

        @Override
        public Path configDir() {
            return net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR.get().resolve("csbox");
        }

        @Override
        public ValidationReport validateFile(Path file) {
            BoxJsonLoader.ValidateResult r = BoxJsonLoader.validateFile(file);
            return new ValidationReport(r.ok(), r.errors().stream().map(LoadError::toChatMessage).toList());
        }

        @Override
        public ValidationReport validatePriceTable() {
            BoxJsonLoader.ValidateResult r = BoxJsonLoader.validatePriceTable();
            return new ValidationReport(r.ok(), r.errors().stream().map(LoadError::toChatMessage).toList());
        }

        @Override
        public List<Component> loadErrors() {
            return BoxJsonLoader.getLastLoadErrors().stream().map(LoadError::toChatMessage).toList();
        }

        @Override
        public boolean topBoardEnabled() {
            return CsgoBox.CONFIG.enableTopBoard();
        }

        @Override
        public Command<CommandSourceStack> lookNbt() {
            return CsboxCommand::showLookNbt;
        }

        @Override
        public String editorUrl() {
            return EditorCommand.EDITOR_URL;
        }
    };

    static {
        CsboxCommandCore.bind(HOOKS);
    }

    /** ChatFormatting is era-stable (1.18.2 renamed TextFormatting away). */
    private static ChatFormatting format(String name) {
        return switch (name) {
            case "green" -> ChatFormatting.GREEN;
            case "yellow" -> ChatFormatting.YELLOW;
            case "aqua" -> ChatFormatting.AQUA;
            case "underline" -> ChatFormatting.UNDERLINE;
            default -> throw new IllegalArgumentException("unknown format: " + name);
        };
    }

    // --- Loader registration ---

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CsboxCommandCore.register(event.getDispatcher());
    }

    // --- nbt look body (era serialization slots) ---

    /** Any player; serializes the crosshair target into a paste-ready items
     *  entry. Three targets, nearest-wins when both rays land: an entity
     *  (its spawn-egg id plus a full entity snapshot under
     *  minecraft:entity_data — movement + UUID keys stripped so the egg
     *  spawns fresh at the use site), a block with block-entity data
     *  (minecraft:block_entity_data), or a plain block (bare {id, count} —
     *  no NBT, which /csbox nbt hand cannot capture). Vanilla middle-click
     *  pick-block captures the same data — this mirrors it server-side
     *  without needing the item in hand. A plain _prices.json price-key
     *  line is always appended: unpriced ids reject the whole box on load. */
    private static int showLookNbt(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        ServerLevel level = source.getLevel();
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getViewVector(1.0F).scale(LOOK_RANGE));
        AABB searchBox = player.getBoundingBox()
                .expandTowards(player.getViewVector(1.0F).scale(LOOK_RANGE)).inflate(1.0D);
        // 26.x narrowed the (Level, Entity, ...) overload's second parameter to
        // Projectile; the 7-arg variant keeps Entity and behaves exactly like
        // the pre-26 6-arg (which delegated here with 0.3F).
        EntityHitResult entityHit = ProjectileUtil.getEntityHitResult(level, player, eye, end, searchBox,
                target -> target != player && !target.isSpectator() && target.isPickable(), 0.3F);
        HitResult blockHit = player.pick(LOOK_RANGE, 0.0F, false);
        double blockDist = blockHit.getType() == HitResult.Type.BLOCK
                ? eye.distanceTo(blockHit.getLocation()) : Double.MAX_VALUE;
        double entityDist = entityHit != null ? eye.distanceTo(entityHit.getLocation()) : Double.MAX_VALUE;
        try {
            if (entityHit != null && entityDist < blockDist) {
                lookEntity(source, level, entityHit.getEntity());
            } else if (blockHit.getType() == HitResult.Type.BLOCK) {
                lookBlock(source, level, ((BlockHitResult) blockHit).getBlockPos());
            } else {
                throw NBT_LOOK_NO_TARGET.create();
            }
        } catch (CommandSyntaxException e) {
            throw e;
        } catch (Exception e) {
            source.sendSuccess(() -> Component.translatable("commands.csgobox.nbt.look.error",
                    e.getMessage()), false);
        }
        return Command.SINGLE_SUCCESS;
    }

    /** Block branch: block-entity data when present; otherwise a bare
     *  {id, count} entry (previously rejected with no_block_entity — plain
     *  blocks need no NBT, and look is the only way to grab their id from
     *  the world without first holding the item). */
    private static void lookBlock(CommandSourceStack source, ServerLevel level, BlockPos pos)
            throws CommandSyntaxException {
        Item item = level.getBlockState(pos).getBlock().asItem();
        if (item == Items.AIR) {
            throw NBT_LOOK_NO_ITEM.create();
        }
        Identifier itemId = BuiltInRegistries.ITEM.getKey(item);
        JsonObject serialized = new JsonObject();
        serialized.addProperty("id", itemId.toString());
        serialized.addProperty("count", 1);
        BlockEntity be = level.getBlockEntity(pos);
        if (be != null) {
            CompoundTag beTag = be.saveWithoutMetadata(level.registryAccess());
            JsonElement beJson = CompoundTag.CODEC.encodeStart(JsonOps.INSTANCE, beTag)
                    .resultOrPartial(err -> CsgoBox.LOGGER.warn(
                            "Partial block-entity serialization for {}: {}", itemId, err))
                    .orElseThrow(() -> new IllegalStateException("block entity serialization failed"));
            JsonObject comps = new JsonObject();
            comps.add("minecraft:block_entity_data", beJson);
            serialized.add("components", comps);
        }
        CsboxCommandCore.sendLookEntry(source, serialized, itemId.toString(),
                level.getBlockState(pos).getBlock().getName().getString());
    }

    /** Entity branch: the spawn egg whose egg type matches the target, plus
     *  a full entity snapshot (id re-added; Pos/Motion/Rotation/UUID stripped
     *  so the egg spawns fresh at its use site). 26.x saves entities through
     *  the ValueOutput tree — TagValueOutput with the discarding reporter
     *  bridges it back to a CompoundTag, with the level's registry access as
     *  lookup context for registry-bound codecs (equipment, effects). */
    private static void lookEntity(CommandSourceStack source, ServerLevel level, Entity entity)
            throws CommandSyntaxException {
        Item egg = SpawnEggItem.byId(entity.getType()).map(Holder::value).orElse(null);
        if (egg == null) {
            throw NBT_LOOK_NO_EGG.create();
        }
        Identifier eggId = BuiltInRegistries.ITEM.getKey(egg);
        TagValueOutput out = TagValueOutput.createWithContext(
                ProblemReporter.DISCARDING, level.registryAccess());
        entity.saveWithoutId(out);
        CompoundTag tag = out.buildResult();
        tag.remove("Pos");
        tag.remove("Motion");
        tag.remove("Rotation");
        tag.remove("UUID");
        tag.putString("id", BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
        JsonElement tagJson = CompoundTag.CODEC.encodeStart(JsonOps.INSTANCE, tag)
                .resultOrPartial(err -> CsgoBox.LOGGER.warn(
                        "Partial entity serialization for {}: {}", eggId, err))
                .orElseThrow(() -> new IllegalStateException("entity serialization failed"));
        JsonObject serialized = new JsonObject();
        serialized.addProperty("id", eggId.toString());
        serialized.addProperty("count", 1);
        JsonObject comps = new JsonObject();
        comps.add("minecraft:entity_data", tagJson);
        serialized.add("components", comps);
        CsboxCommandCore.sendLookEntry(source, serialized, eggId.toString(), entity.getName().getString());
    }
}
