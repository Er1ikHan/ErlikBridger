package io.github.mcbridge.shim.vampirism;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import io.github.mcbridge.shim.external.LegacyExternalLibsBridge;
import io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge;
import io.github.mcbridge.shim.forge.LegacyClientExtensionsAndGuiBridge;
import io.github.mcbridge.shim.forge.LegacyConfigBridge.ModConfigSpec;
import io.github.mcbridge.shim.forge.LegacyDeferredRegisterBridge.DeferredBlock;
import io.github.mcbridge.shim.forge.LegacyDeferredRegisterBridge.DeferredHolder;
import io.github.mcbridge.shim.forge.LegacyDeferredRegisterBridge.DeferredItem;
import io.github.mcbridge.shim.forge.LegacyDeferredRegisterBridge.DeferredRegister;
import io.github.mcbridge.shim.forge.LegacyLifecycleEventsBridge.ParallelDispatchEvent;
import io.github.mcbridge.shim.forge.LegacyModBusEventsBridge;
import io.github.mcbridge.shim.mc.LegacyClientShims;
import io.github.mcbridge.shim.mc.LegacyToolAndArmorItems;
import io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge;
import net.minecraft.ChatFormatting;
import net.minecraft.advancements.predicates.entity.EntityPredicate;
import net.minecraft.advancements.triggers.Criterion;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.ClientAsset;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.PackOutput;
import net.minecraft.data.recipes.RecipeCategory;
import net.minecraft.data.recipes.RecipeOutput;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.functions.LootItemConditionalFunction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Compatibility bridge allowing Werewolves (MC 1.21 NeoForge) to load and operate cleanly
 * alongside Vampirism 26.1.2 + FactionApi 26.1.2 on Minecraft 26.3 Fabric.
 */
@SuppressWarnings({"unchecked", "rawtypes"})
public final class LegacyVampirismBridge {

    private LegacyVampirismBridge() {}

    public static final Identifier PERMANENT_INVISIBLE_MOB_EFFECT =
            Identifier.fromNamespaceAndPath("vampirism", "permanent_invisible");

    public static final KeyMapping MINION_KEY_STUB =
            new KeyMapping(
                    "key.vampirism.minion_task",
                    com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue(),
                    KeyMapping.Category.GAMEPLAY
            );

    // ===================== SHARED REGISTRIES & ACCESSORS =====================

    public static class Keys {
        public static final ResourceKey ENTITY_ACTION = ResourceKey.createRegistryKey(
                Identifier.fromNamespaceAndPath("vampirism", "entityactions"));
        public static final ResourceKey SKILL_NODE = ResourceKey.createRegistryKey(
                Identifier.fromNamespaceAndPath("vampirism", "skill_node"));
    }

    public static Set<Block> getTileEntityValidBlocks(Object blockEntityTypeObj) {
        if (blockEntityTypeObj instanceof BlockEntityType<?> bet) {
            try {
                Field f = BlockEntityType.class.getDeclaredField("validBlocks");
                f.setAccessible(true);
                Object val = f.get(bet);
                if (val instanceof Set<?> s) {
                    return (Set<Block>) s;
                }
            } catch (Throwable ignored) {
            }
        }
        return Set.of();
    }

    public static void setTileEntityValidBlocks(Object blockEntityTypeObj, Set<Block> validBlocks) {
        if (blockEntityTypeObj instanceof BlockEntityType<?> bet && validBlocks != null) {
            try {
                Field f = BlockEntityType.class.getDeclaredField("validBlocks");
                f.setAccessible(true);
                f.set(bet, Set.copyOf(validBlocks));
            } catch (Throwable ignored) {
            }
        }
    }

    public static Object getBiomePresetProvider(Object presetObj) {
        if (presetObj != null) {
            try {
                Field f = MultiNoiseBiomeSourceParameterList.Preset.class.getDeclaredField("provider");
                f.setAccessible(true);
                return f.get(presetObj);
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    public static void setBiomePresetProvider(Object presetObj, Object provider) {
        if (presetObj != null && provider != null) {
            try {
                Field f = MultiNoiseBiomeSourceParameterList.Preset.class.getDeclaredField("provider");
                f.setAccessible(true);
                f.set(presetObj, provider);
            } catch (Throwable ignored) {
            }
        }
    }

    public interface TileEntityTypeAccessor {
        Set<Block> getValidBlocks();
        void setValidBlocks(Set<Block> blocks);
    }

    public interface MultiNoiseBiomeSourceParameterListPresetAccessor {
        Object getProvider();
        void setProvider(Object provider);
    }

    // ===================== TEAM-LAPEN LIB SHIMS =====================

    public interface IInitListener {
        enum Step {
            COMMON_SETUP,
            CLIENT_SETUP,
            LOAD_COMPLETE,
            PROCESS_IMC
        }

        void onInitStep(Step step, ParallelDispatchEvent event);
    }

    public static class HelperLib {
        public static void sync(Entity entity) {
        }
    }

    public static class HelperRegistry {
        public static void registerPlayerEventReceivingCapability(
                LegacyCapabilitiesAndRegistryBridge.AttachmentType<?> type,
                Class<?> playerClass
        ) {
        }

        public static void registerSyncablePlayerCapability(
                LegacyCapabilitiesAndRegistryBridge.AttachmentType<?> type,
                Class<?> playerClass
        ) {
        }
    }

    public static class OptifineHandler {
        public static boolean isShaders() {
            return false;
        }
    }

    public interface ISyncableSaveData {
        default CompoundTag serializeNBT(HolderLookup.Provider provider) {
            return new CompoundTag();
        }

        default void deserializeNBT(HolderLookup.Provider provider, CompoundTag nbt) {
        }

        default CompoundTag serializeUpdateNBT(HolderLookup.Provider provider) {
            return new CompoundTag();
        }

        default void deserializeUpdateNBT(HolderLookup.Provider provider, CompoundTag nbt) {
        }

        default String nbtKey() {
            return "data";
        }
    }

    public static abstract class BasicCommand {
        public BasicCommand() {}
    }

    public static class ModDisplayItemGenerator implements net.minecraft.world.item.CreativeModeTab.DisplayItemsGenerator {
        protected final Set<?> tabItems;
        protected net.minecraft.world.item.CreativeModeTab.ItemDisplayParameters parameters;
        protected net.minecraft.world.item.CreativeModeTab.Output output;

        public ModDisplayItemGenerator(Set<?> tabItems) {
            this.tabItems = tabItems != null ? tabItems : Set.of();
        }

        @Override
        public void accept(
                net.minecraft.world.item.CreativeModeTab.ItemDisplayParameters parameters,
                net.minecraft.world.item.CreativeModeTab.Output output
        ) {
            this.parameters = parameters;
            this.output = output;
            try {
                addItemsToOutput();
            } catch (Throwable ignored) {
            }
        }

        protected void addItemsToOutput() {}

        public void addItem(DeferredHolder<?, ?> item) {
            acceptHolder(item);
        }

        public void addBlock(DeferredHolder<?, ?> block) {
            acceptHolder(block);
        }

        public void addItemGen(DeferredHolder<?, ?> item) {
            acceptHolder(item);
        }

        private void acceptHolder(DeferredHolder<?, ?> holder) {
            if (output != null && holder != null) {
                try {
                    Object val = holder.get();
                    if (val instanceof net.minecraft.world.level.ItemLike il) {
                        output.accept(il);
                    }
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public static class MultilineTooltip extends Tooltip {
        protected final List<Component> components;
        private Tooltip cached;

        public MultilineTooltip(List<Component> components) {
            super(
                    components != null && !components.isEmpty() ? components.get(0) : Component.empty(),
                    components != null && !components.isEmpty() ? components.get(0) : Component.empty(),
                    java.util.Optional.empty(),
                    null
            );
            this.components = components != null ? components : List.of();
        }

        public Tooltip toVanillaTooltip() {
            if (cached == null) {
                Component combined = components.isEmpty() ? Component.empty() : components.get(0);
                cached = Tooltip.create(combined);
            }
            return cached;
        }
    }

    public static class UtilLib {
        public static boolean isInsideStructure(Entity entity, TagKey<?> structureTag) {
            return false;
        }

        public static boolean isValidResourceLocation(String s) {
            return s != null && Identifier.tryParse(s) != null;
        }

        public static boolean never(BlockState state, BlockGetter level, BlockPos pos) {
            return false;
        }

        public static void replaceEntity(LivingEntity oldEntity, LivingEntity newEntity) {
            if (oldEntity == null || newEntity == null) return;
            Level level = oldEntity.level();
            if (level != null && !level.isClientSide()) {
                newEntity.setPos(oldEntity.getX(), oldEntity.getY(), oldEntity.getZ());
                newEntity.setYRot(oldEntity.getYRot());
                newEntity.setXRot(oldEntity.getXRot());
                level.addFreshEntity(newEntity);
                oldEntity.discard();
            }
        }

        public static boolean spawnEntityInWorld(
                ServerLevel level,
                AABB box,
                Entity entity,
                int maxTries,
                List<?> spawns,
                EntitySpawnReason reason
        ) {
            if (level == null || box == null || entity == null) return false;
            entity.setPos((box.minX + box.maxX) * 0.5, box.minY, (box.minZ + box.maxZ) * 0.5);
            return level.addFreshEntity(entity);
        }
    }

    public static abstract class InventoryBlockEntity extends BlockEntity implements Container {
        protected final net.minecraft.core.NonNullList<ItemStack> inventorySlots;

        public InventoryBlockEntity(
                BlockEntityType<?> type,
                BlockPos pos,
                BlockState state,
                int size,
                InventoryContainerMenu.SelectorInfo... selectors
        ) {
            super(type, pos, state);
            this.inventorySlots = net.minecraft.core.NonNullList.withSize(Math.max(1, size), ItemStack.EMPTY);
        }

        public void loadAdditional(CompoundTag tag, HolderLookup.Provider provider) {
        }

        public void saveAdditional(CompoundTag tag, HolderLookup.Provider provider) {
        }

        public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider provider) {
        }

        public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket pkt, HolderLookup.Provider lookupProvider) {
        }

        @Override
        public int getContainerSize() {
            return inventorySlots.size();
        }

        @Override
        public boolean isEmpty() {
            for (ItemStack s : inventorySlots) {
                if (!s.isEmpty()) return false;
            }
            return true;
        }

        @Override
        public ItemStack getItem(int slot) {
            return (slot >= 0 && slot < inventorySlots.size()) ? inventorySlots.get(slot) : ItemStack.EMPTY;
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            return (slot >= 0 && slot < inventorySlots.size())
                    ? net.minecraft.world.ContainerHelper.removeItem(inventorySlots, slot, amount)
                    : ItemStack.EMPTY;
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            return (slot >= 0 && slot < inventorySlots.size())
                    ? net.minecraft.world.ContainerHelper.takeItem(inventorySlots, slot)
                    : ItemStack.EMPTY;
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            if (slot >= 0 && slot < inventorySlots.size()) {
                inventorySlots.set(slot, stack != null ? stack : ItemStack.EMPTY);
                setChanged();
            }
        }

        @Override
        public boolean stillValid(Player player) {
            return true;
        }

        @Override
        public void clearContent() {
            Collections.fill(inventorySlots, ItemStack.EMPTY);
        }
    }

    public static abstract class InventoryContainerMenu extends AbstractContainerMenu {
        public static class SelectorInfo {
            public final Predicate<ItemStack> predicate;
            public final int xDisplay;
            public final int yDisplay;

            public SelectorInfo(Predicate<ItemStack> predicate, int xDisplay, int yDisplay) {
                this.predicate = predicate;
                this.xDisplay = xDisplay;
                this.yDisplay = yDisplay;
            }
        }

        protected final ContainerLevelAccess worldPos;
        protected final Container inventory;

        protected InventoryContainerMenu(
                MenuType<?> containerType,
                int id,
                Inventory playerInventory,
                ContainerLevelAccess worldPos,
                Container inventory,
                SelectorInfo... selectorInfos
        ) {
            super(containerType, id);
            this.worldPos = worldPos != null ? worldPos : ContainerLevelAccess.NULL;
            this.inventory = inventory;
            if (inventory != null && selectorInfos != null) {
                for (int i = 0; i < selectorInfos.length && i < inventory.getContainerSize(); i++) {
                    SelectorInfo info = selectorInfos[i];
                    addSlot(new Slot(inventory, i, info.xDisplay, info.yDisplay) {
                        @Override
                        public boolean mayPlace(ItemStack stack) {
                            return info.predicate == null || info.predicate.test(stack);
                        }
                    });
                }
            }
        }

        protected void addPlayerSlots(Inventory playerInventory) {
            addPlayerSlots(playerInventory, 8, 84);
        }

        protected void addPlayerSlots(Inventory playerInventory, int baseX, int baseY) {
            if (playerInventory == null) return;
            for (int r = 0; r < 3; r++) {
                for (int c = 0; c < 9; c++) {
                    addSlot(new Slot(playerInventory, c + r * 9 + 9, baseX + c * 18, baseY + r * 18));
                }
            }
            for (int c = 0; c < 9; c++) {
                addSlot(new Slot(playerInventory, c, baseX + c * 18, baseY + 58));
            }
        }

        @Override
        public ItemStack quickMoveStack(Player player, int index) {
            return ItemStack.EMPTY;
        }

        @Override
        public boolean stillValid(Player player) {
            return inventory == null || inventory.stillValid(player);
        }
    }

    public static class InventoryHelper {
        public static ItemStack checkItems(Container inv, Item[] items, int[] counts) {
            if (inv == null || items == null || counts == null) return ItemStack.EMPTY;
            for (int i = 0; i < Math.min(items.length, counts.length); i++) {
                int have = 0;
                for (int s = 0; s < inv.getContainerSize(); s++) {
                    ItemStack st = inv.getItem(s);
                    if (!st.isEmpty() && st.is(items[i])) {
                        have += st.getCount();
                    }
                }
                if (have < counts[i]) {
                    return new ItemStack(items[i], counts[i] - have);
                }
            }
            return ItemStack.EMPTY;
        }
    }

    public static class ProgressBar extends AbstractWidget {
        public ProgressBar(int x, int y, int width, Component title) {
            super(x, y, width, 16, title != null ? title : Component.empty());
        }

        public void setColor(int color) {}

        public void setFGColor(int color) {}

        public void setProgress(float progress) {}

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {}

        @Override
        protected void updateWidgetNarration(NarrationElementOutput narrationElementOutput) {}
    }

    public static class HoverList<T> extends AbstractWidget {
        public HoverList(int x, int y, int width, int height) {
            super(x, y, width, height, Component.empty());
        }

        public static <T> Builder<T> builder(int x, int y, int width, int height) {
            return new Builder<>(x, y, width, height);
        }

        public void render(LegacyClientShims.GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {}

        public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
            return false;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {}

        @Override
        protected void updateWidgetNarration(NarrationElementOutput narrationElementOutput) {}

        public static class Builder<T> {
            private final int x, y, width, height;

            Builder(int x, int y, int width, int height) {
                this.x = x;
                this.y = y;
                this.width = width;
                this.height = height;
            }

            public Builder<T> componentsWithClickAndHover(
                    List<Component> components,
                    Consumer<Integer> onClick,
                    BiConsumer<Integer, Boolean> onHover
            ) {
                return this;
            }

            public HoverList<T> build() {
                return new HoverList<>(x, y, width, height);
            }
        }
    }

    public static abstract class BaseItemModelGenerator extends LegacyCapabilitiesAndRegistryBridge.ItemModelProvider {
        protected final String folder = "item/";

        public BaseItemModelGenerator(
                PackOutput output,
                String modid,
                LegacyCapabilitiesAndRegistryBridge.ExistingFileHelper existingFileHelper
        ) {
            super(output, modid, existingFileHelper);
        }

        public LegacyCapabilitiesAndRegistryBridge.ItemModelBuilder item(Item item) {
            return new LegacyCapabilitiesAndRegistryBridge.ItemModelBuilder();
        }

        public LegacyCapabilitiesAndRegistryBridge.ModelBuilder withExistingParent(String name, String parent) {
            return new LegacyCapabilitiesAndRegistryBridge.ModelBuilder();
        }

        public LegacyCapabilitiesAndRegistryBridge.ModelBuilder withExistingParent(String name, Identifier parent) {
            return new LegacyCapabilitiesAndRegistryBridge.ModelBuilder();
        }
    }

    // ===================== FACTION & PLAYER API SHIMS =====================

    public interface IFaction<T extends IFactionEntity> {
        int getColor();
        default IFactionVillage getVillageData() {
            return () -> List.of();
        }
        default Identifier getID() {
            return Identifier.fromNamespaceAndPath("werewolves", "werewolf");
        }
    }

    public interface IFactionVillage {
        List<CaptureEntityEntry<?>> getCaptureEntries();
    }

    public interface IFactionVillageBuilder {
        IFactionVillageBuilder badOmenEffect(Holder<MobEffect> effect);
        IFactionVillageBuilder banner(Function<HolderLookup.Provider, ItemStack> banner);
        IFactionVillageBuilder captureEntities(List<CaptureEntityEntry<?>> entities);
        IFactionVillageBuilder factionVillagerProfession(Supplier<VillagerProfession> profession);
        IFactionVillageBuilder guardSuperClass(Class<? extends PathfinderMob> clazz);
        IFactionVillageBuilder taskMaster(Supplier<EntityType<? extends Mob>> entity);
        IFactionVillageBuilder totem(Supplier<Block> top, Supplier<Block> crafted);
    }

    public interface IPlayableFaction<T extends IFactionPlayer<T>> extends IFaction<T> {
        enum TitleGender {
            UNKNOWN,
            MALE,
            FEMALE
        }

        TextColor getChatColor();
        int getHighestLordLevel();
        Component getLordTitle(int level, TitleGender gender);
    }

    public interface IPlayableFactionBuilder<T extends IFactionPlayer<T>> {
        IPlayableFactionBuilder<T> color(int color);
        IPlayableFactionBuilder<T> chatColor(ChatFormatting formatting);
        IPlayableFactionBuilder<T> name(String key);
        IPlayableFactionBuilder<T> namePlural(String key);
        IPlayableFactionBuilder<T> highestLevel(int level);
        IPlayableFactionBuilder<T> hostileTowardsNeutral();
        ILordPlayerBuilder<T> lord();
        IPlayableFactionBuilder<T> village(Consumer<IFactionVillageBuilder> consumer);
        IPlayableFactionBuilder<T> refinementItems(Function<IRefinementItem.AccessorySlotType, ? extends Item> func);
        IPlayableFactionBuilder<T> addTag(ResourceKey registryKey, TagKey tagKey);
        IPlayableFaction<T> register();
    }

    public interface ILordPlayerBuilder<T extends IFactionPlayer<T>> {
        ILordPlayerBuilder<T> lordLevel(int level);
        ILordPlayerBuilder<T> lordTitle(BiFunction<Integer, IPlayableFaction.TitleGender, Component> func);
        ILordPlayerBuilder<T> enableLordSkills();
        IMinionBuilder<T> minion(Identifier id, Supplier<MinionData> dataSupplier);
        IPlayableFactionBuilder<T> build();
    }

    public interface IMinionBuilder<T extends IFactionPlayer<T>> {
        IMinionCommandBuilder commandBuilder(Supplier<EntityType<?>> typeSupplier);
        ILordPlayerBuilder<T> build();

        interface IMinionCommandBuilder {
            <V> IMinionCommandBuilder with(
                    String name,
                    V defaultVal,
                    ArgumentType<V> argType,
                    BiConsumer<MinionData, V> setter,
                    BiFunction<Object, String, V> getter
            );
            IMinionBuilder build();
        }
    }

    public interface IFactionRegistry {
        <T extends IFactionPlayer<T>> IPlayableFactionBuilder<T> createPlayableFaction(
                Identifier id,
                Class<T> entityInterface,
                Function<Player, T> playerFactory
        );

        <T extends IFactionPlayer<T>> IPlayableFactionBuilder<T> createPlayableFaction(
                Identifier id,
                Class<T> entityInterface,
                Supplier<T> supplier
        );

        IFaction<?> getFaction(Entity entity);

        Predicate<LivingEntity> getPredicate(IFaction<?> thisFaction, boolean ignoreDisguise);

        Predicate<LivingEntity> getPredicate(
                IFaction<?> thisFaction,
                boolean player,
                boolean mob,
                boolean neutralPlayer,
                boolean ignoreDisguise,
                IFaction<?> otherFaction
        );
    }

    public interface IFactionEntity {
        IFaction<?> getFaction();
    }

    public interface IFactionMob extends IFactionEntity {}

    public interface IVillageCaptureEntity extends IFactionEntity {}

    public interface IEntityLeader {
        int getFollowingCount();
        int getMaxFollowerCount();
        LivingEntity getRepresentingEntity();
        boolean increaseFollowerCount();
    }

    public interface IFactionPlayer<T extends IFactionPlayer<T>> extends IFactionEntity {
        Player getRepresentingPlayer();
        default Player asEntity() {
            return getRepresentingPlayer();
        }
        ISkillHandler<T> getSkillHandler();
        IActionHandler<T> getActionHandler();
        int getLevel();
        @Override
        IPlayableFaction<T> getFaction();
    }

    public interface IFactionPlayerHandler {
        IPlayableFaction<?> getCurrentFaction();
        int getCurrentLevel();
        Optional<? extends IFactionPlayer<?>> getCurrentFactionPlayer();
        boolean canJoin(IPlayableFaction<?> faction);
        void joinFaction(IPlayableFaction<?> faction);
        boolean setFactionAndLevel(IPlayableFaction<?> faction, int level);
        boolean setFactionLevel(IPlayableFaction<?> faction, int level);
        int getMaxMinions();
    }

    public interface IExtendedCreatureVampirism {
        int getBlood();
        void setBlood(int blood);
        boolean hasPoisonousBlood();
    }

    public interface IDrinkBloodContext {}

    public static class DrinkBloodContext implements IDrinkBloodContext {
        public DrinkBloodContext(ItemStack stack) {}
    }

    public interface IVampire extends IFactionEntity {
        void drinkBlood(int amt, float saturationMod, IDrinkBloodContext context);
        boolean useBlood(int amt, boolean allowPartial);
    }

    public static class VampirePlayer implements IFactionPlayer<VampirePlayer>, IVampire {
        private final Player player;

        public VampirePlayer(Player player) {
            this.player = player;
        }

        public static VampirePlayer get(Player player) {
            return new VampirePlayer(player);
        }

        @Override public void drinkBlood(int amt, float saturationMod, IDrinkBloodContext context) {}
        @Override public boolean useBlood(int amt, boolean allowPartial) { return false; }
        @Override public Player getRepresentingPlayer() { return player; }
        @Override public ISkillHandler<VampirePlayer> getSkillHandler() { return new SkillHandler<>(this, null); }
        @Override public IActionHandler<VampirePlayer> getActionHandler() { return new ActionHandler<>(this); }
        @Override public int getLevel() { return 0; }
        @Override public IPlayableFaction<VampirePlayer> getFaction() { return null; }
    }

    public static class ExtendedCreature {
        public static Optional<IExtendedCreatureVampirism> getSafe(Entity entity) {
            if (entity instanceof PathfinderMob) {
                return Optional.of(new IExtendedCreatureVampirism() {
                    private int blood = 10;
                    @Override public int getBlood() { return blood; }
                    @Override public void setBlood(int b) { this.blood = b; }
                    @Override public boolean hasPoisonousBlood() { return false; }
                });
            }
            return Optional.empty();
        }
    }

    public static class FactionPlayerHandler implements IFactionPlayerHandler {
        private static final io.github.mcbridge.shim.WeakIdentityMap<Player, FactionPlayerHandler> HANDLERS =
                new io.github.mcbridge.shim.WeakIdentityMap<>();
        private final Player player;
        private IPlayableFaction<?> faction;
        private int level;
        private IFactionPlayer<?> factionPlayer;

        public FactionPlayerHandler(Player player) {
            this.player = player;
        }

        public static FactionPlayerHandler get(Player player) {
            return getOpt(player).orElse(null);
        }

        public static Optional<FactionPlayerHandler> getOpt(Player player) {
            if (player == null) return Optional.empty();
            synchronized (HANDLERS) {
                return Optional.of(HANDLERS.computeIfAbsent(player, FactionPlayerHandler::new));
            }
        }

        public static Optional<? extends IFactionPlayer<?>> getCurrentFactionPlayer(Player player) {
            return getOpt(player).flatMap(FactionPlayerHandler::getCurrentFactionPlayer);
        }

        @Override public IPlayableFaction<?> getCurrentFaction() { return faction; }
        @Override public int getCurrentLevel() { return level; }
        @Override public Optional<? extends IFactionPlayer<?>> getCurrentFactionPlayer() { return Optional.ofNullable(factionPlayer); }
        @Override public boolean canJoin(IPlayableFaction<?> f) { return f != null; }
        @Override public void joinFaction(IPlayableFaction<?> f) { setFactionAndLevel(f, 1); }

        @Override
        public boolean setFactionAndLevel(IPlayableFaction<?> f, int lvl) {
            this.faction = f;
            this.level = lvl;
            if (f instanceof FactionImpl<?> impl && impl.playerFactory != null && player != null) {
                this.factionPlayer = impl.playerFactory.apply(player);
            }
            return true;
        }

        @Override
        public boolean setFactionLevel(IPlayableFaction<?> f, int lvl) {
            if (this.faction == f) {
                this.level = lvl;
                return true;
            }
            return false;
        }

        @Override public int getMaxMinions() { return Math.max(0, level); }
    }

    public static class VampirismAPI {
        private static final Map<Identifier, FactionImpl<?>> FACTIONS = new ConcurrentHashMap<>();
        private static final IFactionRegistry REGISTRY = new IFactionRegistry() {
            @Override
            public <T extends IFactionPlayer<T>> IPlayableFactionBuilder<T> createPlayableFaction(
                    Identifier id,
                    Class<T> entityInterface,
                    Function<Player, T> playerFactory
            ) {
                return new FactionImpl<>(id, playerFactory);
            }

            @Override
            public <T extends IFactionPlayer<T>> IPlayableFactionBuilder<T> createPlayableFaction(
                    Identifier id,
                    Class<T> entityInterface,
                    Supplier<T> supplier
            ) {
                return new FactionImpl<>(id, p -> supplier != null ? supplier.get() : null);
            }

            @Override
            public IFaction<?> getFaction(Entity entity) {
                if (entity instanceof IFactionEntity fe) {
                    return fe.getFaction();
                }
                if (entity instanceof Player p) {
                    return FactionPlayerHandler.getOpt(p).map(FactionPlayerHandler::getCurrentFaction).orElse(null);
                }
                return null;
            }

            @Override
            public Predicate<LivingEntity> getPredicate(IFaction<?> thisFaction, boolean ignoreDisguise) {
                return e -> e != null && getFaction(e) != thisFaction;
            }

            @Override
            public Predicate<LivingEntity> getPredicate(
                    IFaction<?> thisFaction,
                    boolean player,
                    boolean mob,
                    boolean neutralPlayer,
                    boolean ignoreDisguise,
                    IFaction<?> otherFaction
            ) {
                return e -> e != null && getFaction(e) != thisFaction;
            }
        };

        public static IFactionRegistry factionRegistry() {
            return REGISTRY;
        }

        public static IFactionPlayerHandler factionPlayerHandler(Player player) {
            return FactionPlayerHandler.get(player);
        }

        public static IExtendedCreatureVampirism extendedCreatureVampirism(PathfinderMob mob) {
            return ExtendedCreature.getSafe(mob).orElse(null);
        }
    }

    private static final class FactionImpl<T extends IFactionPlayer<T>>
            implements IPlayableFaction<T>, IPlayableFactionBuilder<T> {
        final Identifier id;
        final Function<Player, T> playerFactory;
        int color = 0xFFFFFF;
        ChatFormatting chatFormatting = ChatFormatting.WHITE;
        int maxLevel = 14;
        int maxLordLevel = 5;
        String nameKey;
        String namePluralKey;
        BiFunction<Integer, IPlayableFaction.TitleGender, Component> lordTitleFn;
        final List<CaptureEntityEntry<?>> captureEntries = new ArrayList<>();

        FactionImpl(Identifier id, Function<Player, T> playerFactory) {
            this.id = id;
            this.playerFactory = playerFactory;
        }

        @Override public int getColor() { return color; }
        @Override public Identifier getID() { return id; }
        @Override public IFactionVillage getVillageData() { return () -> captureEntries; }
        @Override public TextColor getChatColor() { return TextColor.fromLegacyFormat(chatFormatting); }
        @Override public int getHighestLordLevel() { return maxLordLevel; }
        @Override public Component getLordTitle(int level, TitleGender gender) {
            return lordTitleFn != null ? lordTitleFn.apply(level, gender) : Component.literal("Lord " + level);
        }
        @Override public IPlayableFactionBuilder<T> color(int c) { this.color = c; return this; }
        @Override public IPlayableFactionBuilder<T> chatColor(ChatFormatting f) { if (f != null) this.chatFormatting = f; return this; }
        @Override public IPlayableFactionBuilder<T> name(String key) { this.nameKey = key; return this; }
        @Override public IPlayableFactionBuilder<T> namePlural(String key) { this.namePluralKey = key; return this; }
        @Override public IPlayableFactionBuilder<T> highestLevel(int level) { this.maxLevel = level; return this; }
        @Override public IPlayableFactionBuilder<T> hostileTowardsNeutral() { return this; }

        @Override
        public ILordPlayerBuilder<T> lord() {
            return new LordBuilderImpl<>(this);
        }

        @Override
        public IPlayableFactionBuilder<T> village(Consumer<IFactionVillageBuilder> c) {
            if (c != null) {
                c.accept(new VillageBuilderImpl<>(this));
            }
            return this;
        }

        @Override public IPlayableFactionBuilder<T> refinementItems(Function<IRefinementItem.AccessorySlotType, ? extends Item> f) { return this; }
        @Override public IPlayableFactionBuilder<T> addTag(ResourceKey registryKey, TagKey tagKey) { return this; }
        @Override
        public IPlayableFaction<T> register() {
            VampirismAPI.FACTIONS.put(id, this);
            registerInFactionApiRegistry(this);
            return this;
        }
    }

    /**
     * Bridges legacy {@code VampirismAPI.factionRegistry()} entries (e.g. {@code werewolves:werewolf})
     * into FactionAPI 26.1.2's {@code factionapi:faction} registry so advancements and codecs resolve them.
     */
    public static void syncFactionsToFactionApi() {
        for (FactionImpl<?> faction : VampirismAPI.FACTIONS.values()) {
            registerInFactionApiRegistry(faction);
        }
    }

    private static void registerInFactionApiRegistry(FactionImpl<?> faction) {
        if (faction == null || faction.id == null) {
            return;
        }
        try {
            Identifier factionRegId = Identifier.fromNamespaceAndPath("factionapi", "faction");
            ResourceKey<Registry<Object>> factionRegKey = ResourceKey.createRegistryKey(factionRegId);
            Registry<?> reg = LegacyModBusEventsBridge.RegistryBuilder.customRegistry(factionRegKey);
            if (reg == null) {
                Object lookedUp = BuiltInRegistries.REGISTRY.getValue(factionRegId);
                if (lookedUp instanceof Registry<?> r) {
                    reg = r;
                }
            }
            if (reg == null || reg.containsKey(faction.id) || !(reg instanceof net.minecraft.core.WritableRegistry<?> writable)) {
                return;
            }
            Class<?> iPlayableFactionClass = Class.forName(
                    "de.teamlapen.faction.api.factions.IPlayableFaction",
                    false,
                    LegacyVampirismBridge.class.getClassLoader()
            );
            String descId = faction.nameKey != null
                    ? faction.nameKey
                    : "text." + faction.id.getNamespace() + "." + faction.id.getPath();
            String pluralId = faction.namePluralKey != null ? faction.namePluralKey : descId + ".plural";
            Object proxy = Proxy.newProxyInstance(
                    iPlayableFactionClass.getClassLoader(),
                    new Class<?>[]{iPlayableFactionClass},
                    (self, method, args) -> switch (method.getName()) {
                        case "getColor" -> faction.getColor();
                        case "getChatColor" -> faction.getChatColor();
                        case "getDescriptionId" -> descId;
                        case "getNameSingular", "getName" -> Component.translatable(descId);
                        case "getNamePlural" -> Component.translatable(pluralId);
                        case "getHighestLordLevel" -> faction.maxLordLevel;
                        case "getHighestReachableLevel" -> faction.maxLevel;
                        case "hasRefinements" -> false;
                        case "getExtensions" -> Map.of();
                        case "getRefinementItems" -> List.of();
                        case "toString" -> faction.id.toString();
                        case "hashCode" -> System.identityHashCode(self);
                        case "equals" -> args != null && args.length == 1 && args[0] == self;
                        default -> null;
                    }
            );
            Field frozenField = null;
            boolean wasFrozen = false;
            boolean needsIntrusiveHolder = false;
            if (reg instanceof net.minecraft.core.MappedRegistry<?> mapped) {
                frozenField = net.minecraft.core.MappedRegistry.class.getDeclaredField("frozen");
                frozenField.setAccessible(true);
                wasFrozen = frozenField.getBoolean(mapped);
                if (wasFrozen) {
                    frozenField.setBoolean(mapped, false);
                }
                Field intrusiveField = net.minecraft.core.MappedRegistry.class.getDeclaredField("unregisteredIntrusiveHolders");
                intrusiveField.setAccessible(true);
                needsIntrusiveHolder = intrusiveField.get(mapped) != null;
            }
            try {
                if (needsIntrusiveHolder && reg instanceof net.minecraft.core.MappedRegistry<?> mapped) {
                    ((net.minecraft.core.MappedRegistry<Object>) mapped).createIntrusiveHolder(proxy);
                }
                net.minecraft.core.WritableRegistry<Object> typed = (net.minecraft.core.WritableRegistry<Object>) writable;
                ResourceKey<Object> entryKey = ResourceKey.create((ResourceKey<Registry<Object>>) (ResourceKey<?>) reg.key(), faction.id);
                typed.register(entryKey, proxy, net.minecraft.core.RegistrationInfo.BUILT_IN);
            } finally {
                if (frozenField != null && wasFrozen) {
                    frozenField.setBoolean(reg, true);
                }
            }
        } catch (ClassNotFoundException ignored) {
            // FactionAPI not installed.
        } catch (Throwable t) {
            System.err.println("[ErlikBridger] Failed bridging faction " + faction.id + " into factionapi:faction: " + t);
        }
    }

    private record VillageBuilderImpl<T extends IFactionPlayer<T>>(FactionImpl<T> owner) implements IFactionVillageBuilder {
        @Override public IFactionVillageBuilder badOmenEffect(Holder<MobEffect> e) { return this; }
        @Override public IFactionVillageBuilder banner(Function<HolderLookup.Provider, ItemStack> b) { return this; }
        @Override public IFactionVillageBuilder captureEntities(List<CaptureEntityEntry<?>> e) { if (e != null) owner.captureEntries.addAll(e); return this; }
        @Override public IFactionVillageBuilder factionVillagerProfession(Supplier<VillagerProfession> p) { return this; }
        @Override public IFactionVillageBuilder guardSuperClass(Class<? extends PathfinderMob> c) { return this; }
        @Override public IFactionVillageBuilder taskMaster(Supplier<EntityType<? extends Mob>> e) { return this; }
        @Override public IFactionVillageBuilder totem(Supplier<Block> top, Supplier<Block> crafted) { return this; }
    }

    private record LordBuilderImpl<T extends IFactionPlayer<T>>(FactionImpl<T> owner) implements ILordPlayerBuilder<T> {
        @Override public ILordPlayerBuilder<T> lordLevel(int level) { owner.maxLordLevel = level; return this; }
        @Override public ILordPlayerBuilder<T> lordTitle(BiFunction<Integer, IPlayableFaction.TitleGender, Component> fn) { owner.lordTitleFn = fn; return this; }
        @Override public ILordPlayerBuilder<T> enableLordSkills() { return this; }
        @Override public IMinionBuilder<T> minion(Identifier mid, Supplier<MinionData> ds) { return new MinionBuilderImpl<>(this); }
        @Override public IPlayableFactionBuilder<T> build() { return owner; }
    }

    private record MinionBuilderImpl<T extends IFactionPlayer<T>>(LordBuilderImpl<T> parent) implements IMinionBuilder<T> {
        @Override public IMinionBuilder.IMinionCommandBuilder commandBuilder(Supplier<EntityType<?>> ts) { return new MinionCommandBuilderImpl<>(this); }
        @Override public ILordPlayerBuilder<T> build() { return parent; }
    }

    private record MinionCommandBuilderImpl<T extends IFactionPlayer<T>>(MinionBuilderImpl<T> parent)
            implements IMinionBuilder.IMinionCommandBuilder {
        @Override public <V> IMinionBuilder.IMinionCommandBuilder with(String n, V dv, ArgumentType<V> at, BiConsumer<MinionData, V> s, BiFunction<Object, String, V> g) { return this; }
        @Override public IMinionBuilder build() { return parent; }
    }

    public static abstract class FactionBasePlayer<T extends IFactionPlayer<T>> implements IFactionPlayer<T>, ISyncableSaveData {
        protected final Player player;

        public FactionBasePlayer(Player player) {
            this.player = player;
        }

        @Override public Player getRepresentingPlayer() { return player; }
        public LivingEntity getRepresentingEntity() { return player; }
        @Override public int getLevel() { return FactionPlayerHandler.getOpt(player).map(FactionPlayerHandler::getCurrentLevel).orElse(0); }
        public boolean isRemote() { return player != null && player.level() != null && player.level().isClientSide(); }
        public void sync(CompoundTag data, boolean all) {}
        public void onUpdate() {}
        public void onDeath(DamageSource src) {}
        public void onLevelChanged(int newLevel, int oldLevel) {}
        @Override public CompoundTag serializeNBT(HolderLookup.Provider p) { return new CompoundTag(); }
        @Override public void deserializeNBT(HolderLookup.Provider p, CompoundTag t) {}
        @Override public CompoundTag serializeUpdateNBT(HolderLookup.Provider p) { return new CompoundTag(); }
        @Override public void deserializeUpdateNBT(HolderLookup.Provider p, CompoundTag t) {}
    }

    public static class LevelAttributeModifier {
        public static void applyModifier(
                Player player,
                Holder attribute,
                String name,
                int level,
                int maxLevel,
                double maxValue,
                double type,
                AttributeModifier.Operation op,
                boolean permanent
        ) {
            if (player == null || attribute == null) return;
            var inst = player.getAttribute(attribute);
            if (inst == null) return;
            Identifier modId = Identifier.fromNamespaceAndPath("werewolves", name.replaceAll("[^a-z0-9_.-]", "_"));
            inst.removeModifier(modId);
            double val = calculateModifierValue(level, maxLevel, maxValue, type);
            if (val != 0) {
                inst.addTransientModifier(new AttributeModifier(modId, val, op));
            }
        }

        public static double calculateModifierValue(int level, int maxLevel, double maxValue, double type) {
            if (maxLevel <= 0) return 0;
            return maxValue * Math.pow((double) level / maxLevel, type);
        }
    }

    // ===================== ACTIONS, SKILLS & REFINEMENTS =====================

    public interface IAction<T extends IFactionPlayer<T>> {
        enum PERM {
            ALLOWED,
            DISABLED,
            DISALLOWED,
            NOT_UNLOCKED,
            COOLDOWN,
            IS_ACTIVE,
            OTHER
        }

        interface ActivationContext {}
    }

    public interface ILastingAction<T extends IFactionPlayer<T>> extends IAction<T> {
        default int getDuration(T player) { return 200; }
        default void onActivatedClient(T player) {}
        default void onDeactivated(T player) {}
        default void onReActivated(T player) {}
        default boolean onUpdate(T player) { return false; }
    }

    public static abstract class DefaultAction<T extends IFactionPlayer<T>> implements IAction<T> {
        public DefaultAction() {}
        public IAction.PERM canUse(T player) { return isEnabled() ? IAction.PERM.ALLOWED : IAction.PERM.DISABLED; }
        public boolean isEnabled() { return true; }
        public void addEffectInstance(T player, net.minecraft.world.effect.MobEffectInstance instance) {
            if (player != null && player.getRepresentingPlayer() != null && instance != null) {
                player.getRepresentingPlayer().addEffect(instance);
            }
        }
        public void removePotionEffect(T player, Holder<net.minecraft.world.effect.MobEffect> effect) {
            if (player != null && player.getRepresentingPlayer() != null && effect != null) {
                player.getRepresentingPlayer().removeEffect(effect);
            }
        }
    }

    public interface IActionHandler<T extends IFactionPlayer<T>> {
        void deactivateAction(ILastingAction<T> action);
        boolean isActionActive(ILastingAction<T> action);
        boolean isActionOnCooldown(IAction<T> action);
        IAction.PERM toggleAction(IAction<T> action, IAction.ActivationContext context);
    }

    public static class ActionHandler<T extends IFactionPlayer<T>> implements IActionHandler<T>, ISyncableSaveData {
        public static class ActivationContext implements IAction.ActivationContext {
            public ActivationContext() {}
        }

        private final T player;
        private final Map<ILastingAction<T>, Integer> activeTimers = new HashMap<>();

        public ActionHandler(T player) {
            this.player = player;
        }

        @Override public void deactivateAction(ILastingAction<T> action) { deactivateAction(action, false, false); }
        public void deactivateAction(ILastingAction<T> action, boolean ignoreLock, boolean full) {
            if (action != null && activeTimers.remove(action) != null) {
                action.onDeactivated(player);
            }
        }
        public void deactivateAllActions() { new ArrayList<>(activeTimers.keySet()).forEach(this::deactivateAction); }
        @Override public boolean isActionActive(ILastingAction<T> action) { return activeTimers.containsKey(action); }
        @Override public boolean isActionOnCooldown(IAction<T> action) { return false; }
        public boolean isActionUnlocked(IAction<T> action) { return true; }
        public void extendActionTimer(ILastingAction<T> action, int ticks) { activeTimers.merge(action, ticks, Integer::sum); }
        public void onActionsReactivated() {}
        public void resetTimers() {}
        public boolean updateActions() { return false; }

        @Override
        public IAction.PERM toggleAction(IAction<T> action, IAction.ActivationContext context) {
            if (action instanceof ILastingAction<T> lasting) {
                if (activeTimers.containsKey(lasting)) {
                    deactivateAction(lasting);
                } else {
                    activeTimers.put(lasting, lasting.getDuration(player));
                }
            }
            return IAction.PERM.ALLOWED;
        }

        @Override public String nbtKey() { return "action_handler"; }
    }

    public interface ISkill<T extends IFactionPlayer<T>> {
        default String getTranslationKey() { return "skill.werewolves.skill"; }
    }

    public interface ISkillHandler<T extends IFactionPlayer<T>> {
        boolean isRefinementEquipped(IRefinement refinement);
        boolean isSkillEnabled(ISkill<T> skill);
        boolean isSkillEnabled(Holder<ISkill<T>> skill);
    }

    public static class SkillHandler<T extends IFactionPlayer<T>> implements ISkillHandler<T>, ISyncableSaveData {
        private final T player;
        private final IPlayableFaction<T> faction;
        private final Set<ISkill<T>> enabled = new LinkedHashSet<>();

        public SkillHandler(T player, IPlayableFaction<T> faction) {
            this.player = player;
            this.faction = faction;
        }

        public void disableAllSkills() { enabled.clear(); }
        public boolean isDirty() { return false; }
        @Override public boolean isRefinementEquipped(IRefinement r) { return false; }
        @Override public boolean isSkillEnabled(ISkill<T> skill) { return skill != null && enabled.contains(skill); }
        @Override public boolean isSkillEnabled(Holder<ISkill<T>> skill) { return skill != null && enabled.contains(skill.value()); }
        @Override public String nbtKey() { return "skill_handler"; }
    }

    public static class VampirismSkill<T extends IFactionPlayer<T>> implements ISkill<T> {
        private Supplier<Component> descriptionSupplier;
        private Consumer<T> onEnableAction;
        private Consumer<T> onDisableAction;

        public VampirismSkill(Either<Object, Object> pointsOrFaction, boolean defaultEnabled) {
            this(pointsOrFaction, 1, defaultEnabled);
        }

        public VampirismSkill(Either<Object, Object> pointsOrFaction, int skillPointCost, boolean defaultEnabled) {}

        public VampirismSkill<T> setDescription(Supplier<Component> description) {
            this.descriptionSupplier = description;
            return this;
        }

        public VampirismSkill<T> setToggleActions(Consumer<T> enable, Consumer<T> disable) {
            this.onEnableAction = enable;
            this.onDisableAction = disable;
            return this;
        }

        protected void onEnabled(T player) {
            if (onEnableAction != null) onEnableAction.accept(player);
        }

        protected void onDisabled(T player) {
            if (onDisableAction != null) onDisableAction.accept(player);
        }
    }

    public static class ActionSkill<T extends IFactionPlayer<T>> extends VampirismSkill<T> {
        public ActionSkill(Supplier<? extends IAction<T>> action, ResourceKey<?> skillTree, boolean defaultEnabled) {
            super(null, 1, defaultEnabled);
        }

        public ActionSkill(Supplier<? extends IAction<T>> action, ResourceKey<?> skillTree, int pointCost, boolean defaultEnabled) {
            super(null, pointCost, defaultEnabled);
        }
    }

    public static class SkillNode {
        public SkillNode(Holder<?>... skills) {}
    }

    public static class SkillTree {
        public SkillTree(
                IPlayableFaction<?> faction,
                EntityPredicate predicate,
                ItemStack icon,
                Component name
        ) {}
    }

    public static class SkillTreeConfiguration {
        public static class SkillTreeNodeConfiguration {
            public SkillTreeNodeConfiguration(Holder<?> node, SkillTreeNodeConfiguration... children) {}
        }

        public SkillTreeConfiguration(
                Holder<?> root,
                Holder<?> skillTree,
                SkillTreeNodeConfiguration... nodes
        ) {}
    }

    public static abstract class SkillTreeProvider {
        public interface SkillTreeOutput {
            Identifier accept(Identifier id, SkillTreeConfiguration config);
        }

        protected final String modId;

        public SkillTreeProvider(PackOutput output, Object lookupProvider, String modId) {
            this.modId = modId;
        }

        protected Identifier modId(String path) {
            return Identifier.fromNamespaceAndPath(modId, path);
        }
    }

    public interface IRefinement {}

    public static class Refinement implements IRefinement {
        public Refinement() {}
    }

    public interface IRefinementSet {
        enum Rarity {
            COMMON(ChatFormatting.WHITE),
            UNCOMMON(ChatFormatting.GREEN),
            RARE(ChatFormatting.BLUE),
            EPIC(ChatFormatting.DARK_PURPLE),
            LEGENDARY(ChatFormatting.GOLD);

            public final ChatFormatting color;

            Rarity(ChatFormatting color) {
                this.color = color;
            }
        }

        int getColor();
    }

    public static class RefinementSet implements IRefinementSet {
        private final Rarity rarity;
        private final int color;

        public RefinementSet(Rarity rarity, int color, Set<? extends Supplier<? extends IRefinement>> refinements) {
            this.rarity = rarity;
            this.color = color;
        }

        @SafeVarargs
        public RefinementSet(Rarity rarity, int color, Supplier<? extends IRefinement>... refinements) {
            this.rarity = rarity;
            this.color = color;
        }

        @Override public int getColor() { return color; }
    }

    public interface IRefinementItem extends ItemLike {
        enum AccessorySlotType {
            AMULET,
            RING,
            OBI_BELT
        }

        IRefinementSet getRefinementSet(ItemStack stack);
    }

    public static class VampireRefinementItem extends Item implements IRefinementItem {
        private final AccessorySlotType slotType;

        public VampireRefinementItem(Item.Properties properties, AccessorySlotType slotType) {
            super(properties);
            this.slotType = slotType;
        }

        @Override
        public IRefinementSet getRefinementSet(ItemStack stack) {
            return null;
        }
    }

    public static class VampirismItemBloodFoodItem extends Item {
        public VampirismItemBloodFoodItem(Item.Properties properties) {
            super(properties);
        }
    }

    public interface IFactionExclusiveItem {
        IFaction<?> getExclusiveFaction(ItemStack stack);
    }

    public interface IItemWithTier {
        enum TIER {
            NORMAL,
            ENHANCED,
            ULTIMATE
        }
    }

    public interface IVampirismCrossbowArrow<T> {}

    public static abstract class WeaponOil {
        private final int color;
        private final int maxDuration;

        public WeaponOil(int color, int maxDuration) {
            this.color = color;
            this.maxDuration = maxDuration;
        }

        public int getColor() { return color; }
        public int getMaxDuration() { return maxDuration; }
        public boolean canBeApplied(ItemStack stack) { return true; }
        public void getDescription(ItemStack stack, Item.TooltipContext context, List<Component> tooltip) {}
    }

    public enum EntityActionTier {
        Low,
        Medium,
        High
    }

    public enum EntityClassType {
        SENSORY,
        DESTRUCTIVE,
        SUPPORTIVE,
        DEFENSIVE;

        public static EntityClassType getEntityClassType(int id) {
            EntityClassType[] v = values();
            return v[Math.floorMod(id, v.length)];
        }

        public static int getID(EntityClassType type) {
            return type != null ? type.ordinal() : 0;
        }

        public static EntityClassType getRandomClass(RandomSource random) {
            EntityClassType[] v = values();
            return v[random != null ? random.nextInt(v.length) : 0];
        }
    }

    public static abstract class DefaultEntityAction {
        public DefaultEntityAction(EntityActionTier tier, EntityClassType... classTypes) {}
    }

    public static class CaptureEntityEntry<T extends Mob> {
        private final Supplier<EntityType<T>> entity;
        private final int weight;

        public CaptureEntityEntry(Supplier<EntityType<T>> entity, int weight) {
            this.entity = entity;
            this.weight = weight;
        }

        public EntityType<T> getEntity() {
            return entity != null ? entity.get() : null;
        }

        public int weight() {
            return weight;
        }
    }

    public interface EffectInstanceWithSource {
        MobEffectInstance getHiddenEffect();
        Identifier getSource();
        void setSource(Identifier source);
    }

    // ===================== ENTITIES, MINIONS & GOALS =====================

    public interface IMinionTask<Q extends MinionData, T extends IFaction<?>> {}

    public static class MinionData implements ISyncableSaveData {
        protected static final org.apache.logging.log4j.Logger LOGGER =
                org.apache.logging.log4j.LogManager.getLogger();
        protected String name = "Minion";
        protected final MinionInventory inventory = new MinionInventory();

        public MinionData() {}

        public MinionData(String name, int invSize) {
            this.name = name;
            this.inventory.setAvailableSize(invSize);
        }

        public int getDefaultInventorySize() { return 9; }
        public MinionInventory getInventory() { return inventory; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public MutableComponent getFormattedName() { return Component.literal(name != null ? name : "Minion"); }
        public void handleMinionAppearanceConfig(String name, List<?> data) {}
        public void resetStats(MinionEntity<?> minion) {}
        public boolean upgradeStat(int statId, MinionEntity<?> minion) { return false; }
        protected void shrinkInventory(MinionEntity<?> minion) {}
    }

    public static class MinionInventory implements Container {
        private int size = 9;
        public MinionInventory setAvailableSize(int size) { this.size = size; return this; }
        @Override public int getContainerSize() { return size; }
        @Override public boolean isEmpty() { return true; }
        @Override public ItemStack getItem(int slot) { return ItemStack.EMPTY; }
        @Override public ItemStack removeItem(int slot, int count) { return ItemStack.EMPTY; }
        @Override public ItemStack removeItemNoUpdate(int slot) { return ItemStack.EMPTY; }
        @Override public void setItem(int slot, ItemStack stack) {}
        @Override public void setChanged() {}
        @Override public boolean stillValid(Player player) { return true; }
        @Override public void clearContent() {}
    }

    public static class MinionTasks {
        public static final DeferredHolder<IMinionTask<?, ?>, IMinionTask<?, ?>> STAY = DeferredHolder.create(
                ResourceKey.create(ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("vampirism", "minion_task")),
                        Identifier.fromNamespaceAndPath("vampirism", "stay")));
    }

    public static class CollectResourcesTask<Q extends MinionData> implements IMinionTask<Q, IFaction<?>> {
        public CollectResourcesTask(IFaction<?> faction, Function<Q, Integer> cooldown, List<?> resources, Supplier<?> itemSupplier) {}
    }

    public static class VampirismEntity extends PathfinderMob {
        public VampirismEntity(EntityType<? extends PathfinderMob> type, Level level) {
            super(type, level);
        }

        public static AttributeSupplier.Builder getAttributeBuilder() {
            return Mob.createMobAttributes()
                    .add(Attributes.MAX_HEALTH, 20.0)
                    .add(Attributes.MOVEMENT_SPEED, 0.3)
                    .add(Attributes.ATTACK_DAMAGE, 4.0);
        }

        public MobCategory getClassification(boolean forSpawnCount) {
            return getType().getCategory();
        }

        protected boolean processInteraction(Player player, Entity target) {
            return false;
        }

        public boolean doHurtTarget(Entity entity) {
            if (this.level() instanceof net.minecraft.server.level.ServerLevel sl) {
                return super.doHurtTarget(sl, entity);
            }
            return false;
        }

        public Level getCommandSenderWorld() {
            return this.level();
        }

        public boolean killedEntity(net.minecraft.server.level.ServerLevel level, LivingEntity entity) {
            return true;
        }

        public void onAddedToLevel() {
        }

        public void addAdditionalSaveData(CompoundTag tag) {
        }

        public void readAdditionalSaveData(CompoundTag tag) {
        }
    }

    public interface IDefaultTaskMasterEntity {}

    public static class VampireBaseEntity extends VampirismEntity {
        public VampireBaseEntity(EntityType<? extends PathfinderMob> type, Level level) {
            super(type, level);
        }
    }

    public static class HunterBaseEntity extends VampirismEntity {
        public HunterBaseEntity(EntityType<? extends PathfinderMob> type, Level level) {
            super(type, level);
        }
    }

    public static class BasicHunterEntity extends HunterBaseEntity {
        public BasicHunterEntity(EntityType<? extends PathfinderMob> type, Level level) {
            super(type, level);
        }

        public static class IMob {}
    }

    public static abstract class MinionEntity<T extends MinionData> extends VampirismEntity implements IFactionMob {
        protected T minionData;

        public MinionEntity(EntityType<? extends PathfinderMob> type, Level level, Predicate<?> factionPredicate) {
            super(type, level);
        }

        public Optional<T> getMinionData() { return Optional.ofNullable(minionData); }
        public void onMinionDataReceived(HolderLookup.Provider provider, T data) { this.minionData = data; }
        public boolean canConsume(ItemStack stack) { return false; }
        public boolean isLord(Player player) { return false; }
        @Override protected void registerGoals() { super.registerGoals(); }
        @Override public InteractionResult mobInteract(Player player, InteractionHand hand) { return super.mobInteract(player, hand); }
        public ItemStack eat(Level level, ItemStack stack, FoodProperties food) { return stack; }
        @Override public IFaction<?> getFaction() { return null; }
        public void changeMinionName(String name) {}
        public void claimMinionSlot(int id, PlayerMinionController controller) {}
        public Optional<Integer> getMinionId() { return Optional.empty(); }
        public void markAsConverted() {}
    }

    public static class PlayerMinionController {
        public void activateTask(int id, IMinionTask<?, ?> task) {}
        public void contactMinions(Consumer<?> consumer) {}
        public int createNewMinionSlot(MinionData data, EntityType<?> entityType) { return 0; }
        public boolean hasFreeMinionSlot() { return false; }
    }

    public static class MinionWorldData {
        public static Optional<MinionWorldData> getData(Level level) { return Optional.of(new MinionWorldData()); }
        public PlayerMinionController getOrCreateController(FactionPlayerHandler handler) { return new PlayerMinionController(); }
    }

    public static class CrossbowArrowEntity extends AbstractArrow {
        public CrossbowArrowEntity(Level level, LivingEntity shooter, ItemStack pickupItemStack, ItemStack weaponStack) {
            super(EntityTypes.ARROW, shooter, level, pickupItemStack, weaponStack);
        }

        public void setEffectsFromItem(ItemStack stack) {}

        @Override
        protected ItemStack getDefaultPickupItem() {
            return ItemStack.EMPTY;
        }
    }

    public static class AttackVillageGoal<T extends VampirismEntity & IVillageCaptureEntity> extends Goal {
        protected TargetingConditions entityPredicate;
        public AttackVillageGoal(T entity) {}
        @Override public boolean canUse() { return false; }
    }

    public static class DefendVillageGoal<T extends PathfinderMob & IVillageCaptureEntity> extends Goal {
        protected TargetingConditions entityPredicate;
        public DefendVillageGoal(T entity) {}
        @Override public boolean canUse() { return false; }
    }

    public static class ForceLookEntityGoal extends Goal {
        public ForceLookEntityGoal(Mob mob) {}
        @Override public boolean canUse() { return false; }
    }

    public static class LookAtClosestVisibleGoal extends Goal {
        public LookAtClosestVisibleGoal(Mob mob, Class<? extends LivingEntity> targetClass, float dist) {}
        public LookAtClosestVisibleGoal(Mob mob, Class<? extends LivingEntity> targetClass, float dist, float chance) {}
        @Override public boolean canUse() { return false; }
    }

    // ===================== CLIENT SCREENS, MODELS & RENDERERS =====================

    public static abstract class VampirismContainerScreen<T extends AbstractContainerMenu> extends AbstractContainerScreen<T> {
        public VampirismContainerScreen(T menu, Inventory playerInventory, Component title) {
            super(menu, playerInventory, title);
        }

        public int getGuiLeft() { return this.leftPos; }
        public int getGuiTop() { return this.topPos; }
    }

    public static class AppearanceScreen<T extends LivingEntity> extends Screen {
        protected final T entity;
        protected int guiLeft;
        protected int guiTop;

        public AppearanceScreen(Component title, T entity, Screen backScreen) {
            super(title);
            this.entity = entity;
        }

        @Override
        protected void init() {
            super.init();
            this.guiLeft = (this.width - 176) / 2;
            this.guiTop = (this.height - 166) / 2;
        }

        public void render(LegacyClientShims.GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {}

        public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
            return false;
        }
    }

    public static class MinionStatsScreen<Q extends MinionData, T extends MinionEntity<Q>> extends Screen {
        protected final T entity;

        public MinionStatsScreen(T entity, int maxStats, Screen backScreen) {
            super(Component.empty());
            this.entity = entity;
        }

        protected void renderLevelRow(LegacyClientShims.GuiGraphics graphics, int x, int y) {}

        protected void renderStatRow(
                LegacyClientShims.GuiGraphics graphics,
                int i,
                MutableComponent name,
                Component val,
                int x,
                int y
        ) {}
    }

    public static class VampirismArmorModel extends Model<Object> {
        public VampirismArmorModel() {
            super(new ModelPart(List.of(), Map.of()), net.minecraft.client.renderer.rendertype.RenderTypes::entityCutout);
        }

        public void copyFromHumanoid(HumanoidModel<?> base) {}
    }

    public static PlayerSkin[] buildDualBipedSkins(Stream<Identifier> stream) {
        java.util.List<PlayerSkin> result = new java.util.ArrayList<>();
        if (stream != null) {
            stream.filter(java.util.Objects::nonNull).forEach(id -> {
                boolean isSlim = id.getPath().toLowerCase(java.util.Locale.ROOT).contains("slim");
                result.add(PlayerSkin.insecure(
                        new ClientAsset.ResourceTexture(id, id),
                        null,
                        null,
                        isSlim ? PlayerModelType.SLIM : PlayerModelType.WIDE
                ));
            });
        }
        if (result.isEmpty()) {
            Identifier fallback = Identifier.withDefaultNamespace("textures/entity/player/wide/steve.png");
            result.add(PlayerSkin.insecure(
                    new ClientAsset.ResourceTexture(fallback, fallback),
                    null,
                    null,
                    PlayerModelType.WIDE
            ));
        }
        return result.toArray(PlayerSkin[]::new);
    }

    public static class DualBipedRenderer<T extends Mob, M extends HumanoidModel<HumanoidRenderState>>
            extends HumanoidMobRenderer<T, HumanoidRenderState, M> {
        public DualBipedRenderer(
                EntityRendererProvider.Context context,
                M modelA,
                M modelB,
                float shadowRadius
        ) {
            super(context, modelA, modelB, shadowRadius);
        }

        @Override
        public HumanoidRenderState createRenderState() {
            return new HumanoidRenderState();
        }

        @Override
        public Identifier getTextureLocation(HumanoidRenderState state) {
            return Identifier.withDefaultNamespace("textures/entity/player/wide/steve.png");
        }

        public PlayerSkin[] separateSlimTextures(Stream<Identifier> stream) {
            return buildDualBipedSkins(stream);
        }
    }

    public static class TaskMasterTypeLayer extends RenderLayer<HumanoidRenderState, HumanoidModel<HumanoidRenderState>> {
        public TaskMasterTypeLayer(RenderLayerParent<HumanoidRenderState, HumanoidModel<HumanoidRenderState>> renderer, Identifier texture) {
            super(renderer);
        }

        @Override
        public void submit(
                com.mojang.blaze3d.vertex.PoseStack poseStack,
                SubmitNodeCollector nodeCollector,
                int packedLight,
                HumanoidRenderState renderState,
                float yRot,
                float xRot
        ) {}
    }

    // ===================== VAMPIRISM CORE, CONFIG, TAGS, EVENTS =====================

    public static class VampirismConfig {
        public static final BalanceConfig BALANCE = new BalanceConfig();
        public static final ClientConfig CLIENT = new ClientConfig();
        public static final CommonConfig COMMON = new CommonConfig();
        public static final ServerConfig SERVER = new ServerConfig();
    }

    public static class BalanceConfig {
        private static final ModConfigSpec.Builder B = new ModConfigSpec.Builder();
        public final ModConfigSpec.DoubleValue crossbowDamageMult = B.defineInRange("crossbowDamageMult", 1.0, 0.1, 10.0);
        public final ModConfigSpec.IntValue garlicDiffuserStartupTime = B.defineInRange("garlicDiffuserStartupTime", 4, 0, 1000);
        public final ModConfigSpec.IntValue hsGarlicDiffuserEnhancedDist = B.defineInRange("hsGarlicDiffuserEnhancedDist", 16, 1, 128);
        public final ModConfigSpec.IntValue miResourceCooldown = B.defineInRange("miResourceCooldown", 1200, 1, 100000);
        public final ModConfigSpec.IntValue vsBloodVisionDistanceSq = B.defineInRange("vsBloodVisionDistanceSq", 256, 1, 4096);
    }

    public static class BalanceMobProps {
        public static final BalanceMobProps mobProps = new BalanceMobProps();
    }

    public static class ClientConfig {
        private static final ModConfigSpec.Builder B = new ModConfigSpec.Builder();
        public final ModConfigSpec.BooleanValue renderScreenOverlay = B.define("renderScreenOverlay", true);
    }

    public static class CommonConfig {
        private static final ModConfigSpec.Builder B = new ModConfigSpec.Builder();
        public final ModConfigSpec.BooleanValue addVampireForestToOverworld = B.define("addVampireForestToOverworld", true);
    }

    public static class ServerConfig {
        private static final ModConfigSpec.Builder B = new ModConfigSpec.Builder();
        public final ModConfigSpec.BooleanValue usePermissions = B.define("usePermissions", false);
    }

    public static class ModBlocks {
        private static final DeferredRegister.Blocks REG = DeferredRegister.createBlocks("vampirism");
        public static final DeferredBlock<Block> TOTEM_TOP = REG.register("totem_top",
                () -> BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath("vampirism", "totem_top")));
    }

    public static class ModItems {
        private static final DeferredRegister.Items REG = DeferredRegister.createItems("vampirism");
        public static final ResourceKey<net.minecraft.world.item.CreativeModeTab> VAMPIRISM_TAB_KEY =
                ResourceKey.create(Registries.CREATIVE_MODE_TAB, Identifier.fromNamespaceAndPath("vampirism", "vampirism"));
        public static final DeferredItem<Item> HUNTER_AXE_NORMAL = REG.register("hunter_axe_normal",
                () -> BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath("vampirism", "hunter_axe_normal")));
        public static final DeferredItem<Item> MOTHER_CORE = REG.register("mother_core",
                () -> BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath("vampirism", "mother_core")));
        public static final DeferredItem<Item> OIL_BOTTLE = REG.register("oil_bottle",
                () -> BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath("vampirism", "oil_bottle")));
    }

    public static class ModAdvancements {
        public static final DeferredHolder<?, ?> TRIGGER_MOTHER_WIN = DeferredHolder.create(
                Registries.TRIGGER_TYPE, Identifier.fromNamespaceAndPath("vampirism", "mother_win"));
    }

    public static class ModStats {
        public static final DeferredHolder<?, ?> CAPTURE_VILLAGE = DeferredHolder.create(
                Registries.CUSTOM_STAT, Identifier.fromNamespaceAndPath("vampirism", "capture_village"));
        public static final DeferredHolder<?, ?> WIN_VILLAGE_CAPTURE = DeferredHolder.create(
                Registries.CUSTOM_STAT, Identifier.fromNamespaceAndPath("vampirism", "win_village_capture"));
    }

    public static class ModParticles {
        public static int spawnParticlesServer(
                Level world, ParticleOptions particle,
                double x, double y, double z, int count,
                double rx, double ry, double rz, double speed
        ) {
            if (world instanceof ServerLevel sl && particle != null) {
                return sl.sendParticles(particle, x, y, z, count, rx, ry, rz, speed);
            }
            return 0;
        }
    }

    public static class ModRegistries {
        public static final net.minecraft.core.RegistrySetBuilder DATA_BUILDER = new net.minecraft.core.RegistrySetBuilder();
    }

    public static class HunterSkills {
        public static final DeferredHolder<ISkill<?>, ISkill<?>> GARLIC_DIFFUSER =
                DeferredHolder.create(ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("faction", "skills")),
                        Identifier.fromNamespaceAndPath("vampirism", "garlic_diffuser"));
        public static final DeferredHolder<ISkill<?>, ISkill<?>> GARLIC_DIFFUSER_IMPROVED =
                DeferredHolder.create(ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("faction", "skills")),
                        Identifier.fromNamespaceAndPath("vampirism", "garlic_diffuser_improved"));
    }

    public static class LordSkills {
        public static final DeferredHolder<ISkill<?>, ISkill<?>> LORD_ATTACK_SPEED =
                DeferredHolder.create(ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("faction", "skills")),
                        Identifier.fromNamespaceAndPath("vampirism", "lord_attack_speed"));
        public static final DeferredHolder<ISkill<?>, ISkill<?>> LORD_SPEED =
                DeferredHolder.create(ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("faction", "skills")),
                        Identifier.fromNamespaceAndPath("vampirism", "lord_speed"));
        public static final DeferredHolder<ISkill<?>, ISkill<?>> MINION_RECOVERY =
                DeferredHolder.create(ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("faction", "skills")),
                        Identifier.fromNamespaceAndPath("vampirism", "minion_recovery"));
    }

    public static class ModTags {
        public static class Blocks {
            public Blocks() {}
        }

        public static class Items {
            public Items() {}
        }

        public static class Entities {
            public static final TagKey<EntityType<?>> HUNTER =
                    TagKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath("vampirism", "hunter"));
            public static final TagKey<EntityType<?>> ADVANCED_HUNTER =
                    TagKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath("vampirism", "advanced_hunter"));
            public static final TagKey<EntityType<?>> VAMPIRE =
                    TagKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath("vampirism", "vampire"));
            public static final TagKey<EntityType<?>> ADVANCED_VAMPIRE =
                    TagKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath("vampirism", "advanced_vampire"));
        }

        public static class Biomes {
            public static final TagKey<Biome> IS_FACTION_BIOME =
                    TagKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("vampirism", "is_faction_biome"));
        }

        public static class Professions {
            public static final TagKey<VillagerProfession> HAS_FACTION =
                    TagKey.create(Registries.VILLAGER_PROFESSION, Identifier.fromNamespaceAndPath("vampirism", "has_faction"));
        }
    }

    public interface ITotem {
        AABB getVillageArea();
    }

    public interface ICaptureAttributes {
        AABB getVillageArea();
    }

    public static class VampirismVillageEvent {
        public static class MakeAggressive extends LegacyModBusEventsBridge.Event {
            public IFaction<?> getControllingFaction() { return null; }
            public Villager getOldVillager() { return null; }
        }

        public static class SpawnNewVillager extends LegacyModBusEventsBridge.Event {
            public IFaction<?> getControllingFaction() { return null; }
            public Villager getNewVillager() { return null; }
        }

        public static class VillagerCaptureFinish {
            public static class Pre extends LegacyModBusEventsBridge.Event {
                public IFaction<?> getCapturingFaction() { return null; }
                public IFaction<?> getControllingFaction() { return null; }
                public ITotem getTotem() { return () -> new AABB(0, 0, 0, 1, 1, 1); }
                public AABB getVillageArea() { return new AABB(0, 0, 0, 1, 1, 1); }
                public boolean isForced() { return false; }
            }

            public static class Post extends LegacyModBusEventsBridge.Event {
                public IFaction<?> getCapturingFaction() { return null; }
                public AABB getVillageArea() { return new AABB(0, 0, 0, 1, 1, 1); }
                public Level getWorld() { return null; }
            }
        }
    }

    public static class BlocksAndEffectsHelper {
        private BlocksAndEffectsHelper() {}
    }

    public static class BadOmenEffect extends MobEffect {
        public BadOmenEffect() {
            super(MobEffectCategory.NEUTRAL, 0x200000);
        }

        public static void handlePotentialBannerKill(Entity source, IFactionEntity victim) {}
    }

    public static class TotemTopBlock extends Block {
        public TotemTopBlock(boolean crafted, Identifier texture) {
            super(io.github.mcbridge.shim.mc.LegacyToolAndArmorItems.applyPendingBlockId(Block.Properties.of()));
        }
    }

    public static class TotemBlockEntity extends BlockEntity {
        public TotemBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        public IFaction<?> getControllingFaction() { return null; }
    }

    public static class ServerboundAppearancePacket implements CustomPacketPayload {
        public ServerboundAppearancePacket(int entityId, String name, int... data) {}

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return new Type<>(Identifier.fromNamespaceAndPath("vampirism", "appearance"));
        }
    }

    public static class RegUtil {
        public static IAction<?> getAction(Identifier id) { return null; }
        public static Identifier id(IAction<?> action) { return Identifier.fromNamespaceAndPath("werewolves", "action"); }
        public static Identifier id(ISkill<?> skill) { return Identifier.fromNamespaceAndPath("werewolves", "skill"); }
        public static Identifier id(EntityType<?> type) { return BuiltInRegistries.ENTITY_TYPE.getKey(type); }
        public static Identifier id(Item item) { return BuiltInRegistries.ITEM.getKey(item); }
        public static Identifier id(Block block) { return BuiltInRegistries.BLOCK.getKey(block); }
    }

    public static class Helper {
        public Helper() {}
        public static boolean isVampire(Entity entity) { return false; }
        public static boolean isHunter(Entity entity) { return false; }
    }

    public static class DamageHandler {
        public DamageHandler() {}
        public static boolean hurtVanilla(Entity target, Function<Object, DamageSource> sourceFn, float amount) {
            return false;
        }
    }

    public static class LordTitles {
        public LordTitles() {}
    }

    public static class ScoreboardUtil {
        public static void updateScoreboard(Player player, ObjectiveCriteria criteria, int value) {}
    }

    public static class TotemHelper {
        public static Optional<ITotem> getTotemNearPos(ServerLevel level, BlockPos pos, boolean mustBeCaptured) {
            return Optional.empty();
        }
    }

    // ===================== ADVANCEMENTS, DATA BUILDERS, TASKS, WORLDGEN =====================

    public static class FactionCriterionTrigger {
        public static class TriggerInstance {
            public static Criterion<?> level(IPlayableFaction<?> faction, int level) {
                return null;
            }

            public static Criterion<?> lord(IPlayableFaction<?> faction, int level) {
                return null;
            }
        }
    }

    public static class FactionSubPredicate {
        public static FactionSubPredicate faction(IPlayableFaction<?> faction) {
            return new FactionSubPredicate();
        }
    }

    public static class PlayerFactionSubPredicate {
        public static PlayerFactionSubPredicate faction(IPlayableFaction<?> faction) {
            return new PlayerFactionSubPredicate();
        }

        public static PlayerFactionSubPredicate lord(IPlayableFaction<?> faction) {
            return new PlayerFactionSubPredicate();
        }
    }

    public interface Task {}
    public interface TaskReward {}
    public interface TaskUnlocker {}

    public static class LordLevelReward implements TaskReward {
        public LordLevelReward(int level) {}
    }

    public static class RefinementItemReward implements TaskReward {
        public RefinementItemReward(IFaction<?> faction) {}
        public RefinementItemReward(IFaction<?> faction, IRefinementSet.Rarity rarity) {}
    }

    public static class LordLvlUnlocker implements TaskUnlocker {
        public LordLvlUnlocker(int level) {}
        public LordLvlUnlocker(int level, boolean exact) {}
    }

    public static class LvlUnlocker implements TaskUnlocker {
        public LvlUnlocker(int level) {}
    }

    public static class TaskBuilder {
        public static TaskBuilder builder(ResourceKey<Task> key) { return new TaskBuilder(); }
        public TaskBuilder defaultTitle() { return this; }
        public TaskBuilder unlockedBy(TaskUnlocker unlocker) { return this; }
        public TaskBuilder setReward(TaskReward reward) { return this; }
        public TaskBuilder setReward(ItemStack stack) { return this; }
        public TaskBuilder addRequirement(Identifier id, int amt) { return this; }
        public TaskBuilder addRequirement(TagKey<?> tag, int amt) { return this; }
        public TaskBuilder addRequirement(EntityType<?> type, int amt) { return this; }
        public TaskBuilder addRequirement(ItemStack stack) { return this; }
        public Task build() { return new Task() {}; }
    }

    public static class TaskBoardMenu extends AbstractContainerMenu {
        TaskBoardMenu(int id) { super(null, id); }
        @Override public ItemStack quickMoveStack(Player player, int index) { return ItemStack.EMPTY; }
        @Override public boolean stillValid(Player player) { return false; }
    }

    public static class AlchemicalCauldronRecipeBuilder {
        public static AlchemicalCauldronRecipeBuilder cauldronRecipe(Item result) { return new AlchemicalCauldronRecipeBuilder(); }
        public AlchemicalCauldronRecipeBuilder experience(float exp) { return this; }
        public AlchemicalCauldronRecipeBuilder withFluid(ItemLike... fluids) { return this; }
        public AlchemicalCauldronRecipeBuilder withIngredient(ItemLike... items) { return this; }
        public AlchemicalCauldronRecipeBuilder withIngredient(TagKey<Item> tag) { return this; }
        public AlchemicalCauldronRecipeBuilder withSkills(ISkill<?>... skills) { return this; }
        public void save(RecipeOutput output, Identifier id) {}
    }

    public static class AlchemyTableRecipeBuilder {
        public static AlchemyTableRecipeBuilder builder(Holder<?> oilOrItem) { return new AlchemyTableRecipeBuilder(); }
        public AlchemyTableRecipeBuilder oilIngredient(Holder<?> oil) { return this; }
        public AlchemyTableRecipeBuilder bloodOilIngredient() { return this; }
        public AlchemyTableRecipeBuilder input(Ingredient ingredient) { return this; }
        public AlchemyTableRecipeBuilder unlockedBy(String name, Criterion<?> criterion) { return this; }
        public void save(RecipeOutput output, Identifier id) {}
    }

    public static class ShapedWeaponTableRecipeBuilder {
        public static ShapedWeaponTableRecipeBuilder shapedWeaponTable(RecipeCategory category, ItemLike result, int count) {
            return new ShapedWeaponTableRecipeBuilder();
        }
        public ShapedWeaponTableRecipeBuilder pattern(String pattern) { return this; }
        public ShapedWeaponTableRecipeBuilder define(Character ch, TagKey<Item> tag) { return this; }
        public ShapedWeaponTableRecipeBuilder lava(int lava) { return this; }
        public ShapedWeaponTableRecipeBuilder unlockedBy(String name, Criterion<?> criterion) { return this; }
        public void save(RecipeOutput output, Identifier id) {}
    }

    public static class ExtendedAddSpawnsBiomeModifier {
        public static class ExtendedSpawnData {
            public ExtendedSpawnData(EntityType<?> type, int weight, int min, int max, MobCategory category) {}
        }

        public ExtendedAddSpawnsBiomeModifier(HolderSet<Biome> biomes, HolderSet<Biome> excluded, List<ExtendedSpawnData> spawners) {}

        public static ExtendedAddSpawnsBiomeModifier singleSpawn(
                HolderSet<Biome> biomes,
                HolderSet<Biome> excluded,
                ExtendedSpawnData data
        ) {
            return new ExtendedAddSpawnsBiomeModifier(biomes, excluded, List.of(data));
        }
    }

    public static class AddBookNbtFunction {
        public static LootItemConditionalFunction.Builder<?> builder() {
            return null;
        }
    }

    public static class RefinementSetFunction {
        public static LootItemConditionalFunction.Builder<?> builder(IFaction<?> faction) {
            return null;
        }
    }

    // ===================== GUIDE-API COMPATIBILITY STUBS =====================

    public static class GuideBook {
        public static String translate(String key, Object... args) { return key; }
        public static MutableComponent translateComponent(String key, Object... args) { return Component.translatable(key, args); }
    }

    public static class EntryText {
        public EntryText(List<?> pages, Component title) {}
    }

    public static class PageTable {
        public static class Builder {
            public Builder(int columns) {}
            public Builder setHeadline(MutableComponent headline) { return this; }
            public Builder addLine(Object... cols) { return this; }
            public Builder addLine(Component... cols) { return this; }
            public PageTable build() { return new PageTable(); }
        }
    }

    public static class VampirismGuideBookCategoriesEvent extends LegacyModBusEventsBridge.Event {
        public final List<Object> categories = new ArrayList<>();
    }

    // ===================== WEREWOLVES STATIC ACCESSOR & MISSING INTERFACE BRIDGES =====================

    public interface IEntityCrossbowArrow {
        void onHitEntity(net.minecraft.world.phys.EntityHitResult result);
    }

    public static net.minecraft.data.BlockFamily.Builder werewolvesFamilyBuilder(net.minecraft.world.level.block.Block base) {
        return new net.minecraft.data.BlockFamily.Builder(base);
    }

    public static net.minecraft.ChatFormatting smithingDescriptionFormat() {
        return net.minecraft.ChatFormatting.BLUE;
    }

    public static net.minecraft.ChatFormatting smithingTitleFormat() {
        return net.minecraft.ChatFormatting.GRAY;
    }

    public static Identifier smithingEmptySlotHelmet() {
        return Identifier.withDefaultNamespace("item/empty_armor_slot_helmet");
    }

    public static Identifier smithingEmptySlotChestplate() {
        return Identifier.withDefaultNamespace("item/empty_armor_slot_chestplate");
    }

    public static Identifier smithingEmptySlotLeggings() {
        return Identifier.withDefaultNamespace("item/empty_armor_slot_leggings");
    }

    public static Identifier smithingEmptySlotBoots() {
        return Identifier.withDefaultNamespace("item/empty_armor_slot_boots");
    }

    private static final java.util.Set<net.minecraft.world.item.Item> FALLBACK_EXPLOSION_RESISTANT =
            java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    public static java.util.Set<net.minecraft.world.item.Item> vanillaExplosionResistant() {
        return FALLBACK_EXPLOSION_RESISTANT;
    }

    public static Object clientModLoaderError() {
        return null;
    }

    public static Object createRenderTypeSafe(String name, Object format, Object mode, int bufferSize, Object state) {
        return null;
    }
}
