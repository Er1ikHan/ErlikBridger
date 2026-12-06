package io.github.mcbridge.shim.forge;

import io.github.mcbridge.shim.forge.LegacyModBusEventsBridge.Event;
import io.github.mcbridge.shim.forge.LegacyModBusEventsBridge.ICancellableEvent;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Common/server NeoForge & Forge gameplay event classes referenced across Vampirism, Werewolves,
 * Twilight Forest, Book of Dragons, and Legendary Monsters.
 */
public final class LegacyGameplayEventsBridge {

    private LegacyGameplayEventsBridge() {}

    public static class EntityEvent extends Event {
        private final Entity entity;
        public EntityEvent(Entity entity) { this.entity = entity; }
        public Entity getEntity() { return entity; }

        public static class Size extends EntityEvent {
            private EntityDimensions newSize;
            public Size(Entity entity, EntityDimensions size) { super(entity); this.newSize = size; }
            public EntityDimensions getNewSize() { return newSize; }
            public void setNewSize(EntityDimensions size) { this.newSize = size; }
        }
    }

    public static class EntityJoinLevelEvent extends EntityEvent implements ICancellableEvent {
        private final Level level;
        private final boolean loadedFromDisk;
        public EntityJoinLevelEvent(Entity entity, Level level) { this(entity, level, false); }
        public EntityJoinLevelEvent(Entity entity, Level level, boolean loadedFromDisk) {
            super(entity);
            this.level = level;
            this.loadedFromDisk = loadedFromDisk;
        }
        public Level getLevel() { return level; }
        public boolean loadedFromDisk() { return loadedFromDisk; }
    }

    public static class EntityLeaveLevelEvent extends EntityEvent {
        private final Level level;
        public EntityLeaveLevelEvent(Entity entity, Level level) { super(entity); this.level = level; }
        public Level getLevel() { return level; }
    }

    public static class EntityMountEvent extends EntityEvent implements ICancellableEvent {
        private final Entity mounting;
        private final Entity beingMounted;
        private final boolean isMounting;
        public EntityMountEvent(Entity mounting, Entity beingMounted, Level level, boolean isMounting) {
            super(mounting); this.mounting = mounting; this.beingMounted = beingMounted; this.isMounting = isMounting;
        }
        public Entity getEntityMounting() { return mounting; }
        public Entity getEntityBeingMounted() { return beingMounted; }
        public boolean isMounting() { return isMounting; }
        public boolean isDismounting() { return !isMounting; }
    }

    public static class EntityTeleportEvent extends EntityEvent implements ICancellableEvent {
        private double targetX, targetY, targetZ;
        public EntityTeleportEvent(Entity entity, double x, double y, double z) {
            super(entity); this.targetX = x; this.targetY = y; this.targetZ = z;
        }
        public double getTargetX() { return targetX; }
        public double getTargetY() { return targetY; }
        public double getTargetZ() { return targetZ; }
        public void setTargetX(double x) { this.targetX = x; }
        public void setTargetY(double y) { this.targetY = y; }
        public void setTargetZ(double z) { this.targetZ = z; }
        public Vec3 getTarget() { return new Vec3(targetX, targetY, targetZ); }

        public static class EnderEntity extends EntityTeleportEvent {
            public EnderEntity(LivingEntity entity, double x, double y, double z) { super(entity, x, y, z); }
        }
    }

    public static class ProjectileImpactEvent extends EntityEvent implements ICancellableEvent {
        private final HitResult rayTraceResult;
        public ProjectileImpactEvent(Projectile projectile, HitResult result) { super(projectile); this.rayTraceResult = result; }
        public Projectile getProjectile() { return (Projectile) getEntity(); }
        public HitResult getRayTraceResult() { return rayTraceResult; }
    }

    public static class EntityInvulnerabilityCheckEvent extends EntityEvent {
        private final DamageSource source;
        private boolean invulnerable;
        public EntityInvulnerabilityCheckEvent(Entity e, DamageSource src, boolean orig) {
            super(e); this.source = src; this.invulnerable = orig;
        }
        public DamageSource getSource() { return source; }
        public boolean isInvulnerable() { return invulnerable; }
        public void setInvulnerable(boolean v) { this.invulnerable = v; }
    }

    public static class LivingEvent extends EntityEvent {
        public LivingEvent(LivingEntity entity) { super(entity); }
        @Override public LivingEntity getEntity() { return (LivingEntity) super.getEntity(); }

        public static class LivingTickEvent extends LivingEvent {
            public LivingTickEvent(LivingEntity entity) { super(entity); }
        }

        public static class LivingJumpEvent extends LivingEvent {
            public LivingJumpEvent(LivingEntity entity) { super(entity); }
        }

        public static class LivingVisibilityEvent extends LivingEvent {
            private final Entity lookingEntity;
            private double visibilityModifier = 1.0;
            public LivingVisibilityEvent(LivingEntity entity, Entity looking) { super(entity); this.lookingEntity = looking; }
            public Entity getLookingEntity() { return lookingEntity; }
            public void modifyVisibility(double mod) { visibilityModifier *= mod; }
            public double getVisibilityModifier() { return visibilityModifier; }
        }
    }

    public static class LivingIncomingDamageEvent extends LivingEvent implements ICancellableEvent {
        private final DamageSource source;
        private float amount;
        private final DamageContainer container;
        public LivingIncomingDamageEvent(LivingEntity entity, DamageSource src, float amount) {
            super(entity); this.source = src; this.amount = amount;
            this.container = new DamageContainer(src, amount);
        }
        public DamageSource getSource() { return source; }
        public float getAmount() { return amount; }
        public void setAmount(float amount) {
            this.amount = amount;
            if (container != null) {
                container.setNewDamage(amount);
            }
        }
        public DamageContainer getContainer() { return container; }
    }

    public static class LivingDamageEvent extends LivingEvent implements ICancellableEvent {
        private final DamageSource source;
        private float amount;
        public LivingDamageEvent() { super(null); this.source = null; }
        public LivingDamageEvent(LivingEntity e, DamageSource s, float amount) { super(e); this.source = s; this.amount = amount; }
        public DamageSource getSource() { return source; }
        public float getAmount() { return amount; }
        public void setAmount(float amount) { this.amount = amount; }

        public static class Pre extends LivingEvent {
            private DamageContainer container;
            public Pre(LivingEntity e, DamageContainer c) { super(e); this.container = c; }
            public DamageContainer getContainer() { return container; }
            public DamageSource getSource() { return container != null ? container.getSource() : null; }
            public float getNewDamage() { return container != null ? container.getNewDamage() : 0f; }
            public void setNewDamage(float d) { if (container != null) container.setNewDamage(d); }
        }

        public static class Post extends LivingEvent {
            private final DamageSource source;
            private final float newDamage;
            public Post(LivingEntity e, DamageSource s, float d) { super(e); this.source = s; this.newDamage = d; }
            public DamageSource getSource() { return source; }
            public float getNewDamage() { return newDamage; }
        }
    }

    public static class DamageContainer {
        private final DamageSource source;
        private float originalDamage;
        private float newDamage;

        public DamageContainer(DamageSource source, float damage) {
            this.source = source; this.originalDamage = damage; this.newDamage = damage;
        }

        public DamageSource getSource() { return source; }
        public float getOriginalDamage() { return originalDamage; }
        public float getNewDamage() { return newDamage; }
        public void setNewDamage(float dmg) { this.newDamage = dmg; }
        public void addModifier(Reduction type, IReductionFunction fn) {}

        public enum Reduction { ARMOR, ENCHANTMENTS, MOB_EFFECTS, ABSORPTION }
    }

    @FunctionalInterface
    public interface IReductionFunction {
        float modify(DamageContainer container, float currentReduction);
    }

    @FunctionalInterface
    public interface IDeathMessageProvider {
        Component getDeathMessage(LivingEntity entity, DamageSource source);
    }

    public static class LivingDeathEvent extends LivingEvent implements ICancellableEvent {
        private final DamageSource source;
        public LivingDeathEvent(LivingEntity entity, DamageSource source) { super(entity); this.source = source; }
        public DamageSource getSource() { return source; }
    }

    public static class LivingKnockBackEvent extends LivingEvent implements ICancellableEvent {
        private float strength;
        private double ratioX, ratioZ;
        public LivingKnockBackEvent(LivingEntity entity, float s, double rx, double rz) {
            super(entity); this.strength = s; this.ratioX = rx; this.ratioZ = rz;
        }
        public float getStrength() { return strength; }
        public void setStrength(float s) { this.strength = s; }
        public double getRatioX() { return ratioX; }
        public double getRatioZ() { return ratioZ; }
    }

    public static class LivingFallEvent extends LivingEvent implements ICancellableEvent {
        private float distance;
        private float damageMultiplier = 1.0F;
        public LivingFallEvent(LivingEntity e, float d, float mult) { super(e); this.distance = d; this.damageMultiplier = mult; }
        public float getDistance() { return distance; }
        public void setDistance(float d) { this.distance = d; }
        public float getDamageMultiplier() { return damageMultiplier; }
        public void setDamageMultiplier(float m) { this.damageMultiplier = m; }
    }

    public static class LivingChangeTargetEvent extends LivingEvent implements ICancellableEvent {
        private LivingEntity newTarget;
        public LivingChangeTargetEvent(LivingEntity entity, LivingEntity newTarget) { super(entity); this.newTarget = newTarget; }
        public LivingEntity getNewAboutToBeSetTarget() { return newTarget; }
        public void setNewAboutToBeSetTarget(LivingEntity target) { this.newTarget = target; }
        public LivingEntity getNewTarget() { return newTarget; }
        public void setNewTarget(LivingEntity target) { this.newTarget = target; }
    }

    public static class LivingEquipmentChangeEvent extends LivingEvent {
        private final EquipmentSlot slot;
        private final ItemStack from, to;
        public LivingEquipmentChangeEvent(LivingEntity e, EquipmentSlot slot, ItemStack from, ItemStack to) {
            super(e); this.slot = slot; this.from = from; this.to = to;
        }
        public EquipmentSlot getSlot() { return slot; }
        public ItemStack getFrom() { return from; }
        public ItemStack getTo() { return to; }
    }

    public static class LivingConversionEvent extends LivingEvent {
        public LivingConversionEvent(LivingEntity entity) { super(entity); }

        public static class Post extends LivingConversionEvent {
            private final LivingEntity outcome;
            public Post(LivingEntity entity, LivingEntity outcome) { super(entity); this.outcome = outcome; }
            public LivingEntity getOutcome() { return outcome; }
        }
    }

    public static class LivingEntityUseItemEvent extends LivingEvent {
        private final ItemStack item;
        private int duration;
        public LivingEntityUseItemEvent(LivingEntity e, ItemStack item, int duration) {
            super(e); this.item = item; this.duration = duration;
        }
        public ItemStack getItem() { return item; }
        public int getDuration() { return duration; }
        public void setDuration(int d) { this.duration = d; }

        public static class Start extends LivingEntityUseItemEvent implements ICancellableEvent {
            public Start(LivingEntity e, ItemStack i, int d) { super(e, i, d); }
        }

        public static class Finish extends LivingEntityUseItemEvent {
            private ItemStack result;
            public Finish(LivingEntity e, ItemStack i, int d, ItemStack result) { super(e, i, d); this.result = result; }
            public ItemStack getResultStack() { return result; }
            public void setResultStack(ItemStack r) { this.result = r; }
        }
    }

    public static class MobEffectEvent extends LivingEvent {
        protected final MobEffectInstance effectInstance;
        public MobEffectEvent(LivingEntity entity, MobEffectInstance effect) { super(entity); this.effectInstance = effect; }
        public MobEffectInstance getEffectInstance() { return effectInstance; }

        public static class Added extends MobEffectEvent {
            public Added(LivingEntity e, MobEffectInstance oldEffect, MobEffectInstance newEffect, Entity source) { super(e, newEffect); }
        }

        public static class Applicable extends MobEffectEvent {
            private Result applicationResult = Result.DEFAULT;
            public Applicable(LivingEntity e, MobEffectInstance eff) { super(e, eff); }
            public Result getApplicationResult() { return applicationResult; }
            public void setApplicationResult(Result r) { this.applicationResult = r; }
            public void setResult(Result r) { this.applicationResult = r; }
            public enum Result { APPLY, DO_NOT_APPLY, DEFAULT }
        }

        public static class Expired extends MobEffectEvent {
            public Expired(LivingEntity e, MobEffectInstance eff) { super(e, eff); }
        }

        public static class Remove extends MobEffectEvent implements ICancellableEvent {
            public Remove(LivingEntity e, MobEffectInstance eff) { super(e, eff); }
            public net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> getEffect() {
                return effectInstance != null ? effectInstance.getEffect() : null;
            }
        }
    }

    public static class FinalizeSpawnEvent extends LivingEvent implements ICancellableEvent {
        private final EntitySpawnReason spawnType;
        public FinalizeSpawnEvent(Mob mob, EntitySpawnReason type) { super(mob); this.spawnType = type; }
        public EntitySpawnReason getSpawnType() { return spawnType; }
        @Override public Mob getEntity() { return (Mob) super.getEntity(); }
    }

    public static class MobSpawnEvent extends LivingEvent {
        public MobSpawnEvent(Mob mob) { super(mob); }

        public static class SpawnPlacementCheck extends MobSpawnEvent {
            private Result result = Result.DEFAULT;
            public SpawnPlacementCheck(Mob mob) { super(mob); }
            public void setResult(Result r) { this.result = r; }
            public Result getPlacementCheckResult() { return result; }
            public ServerLevelAccessor getLevel() {
                return getEntity() != null && getEntity().level() instanceof ServerLevelAccessor sla ? sla : null;
            }
            public enum Result { SUCCEED, DEFAULT, FAIL }
        }

        public static class FinalizeSpawn extends MobSpawnEvent implements ICancellableEvent {
            public FinalizeSpawn(Mob mob) { super(mob); }
            public ServerLevelAccessor getLevel() {
                return getEntity() != null && getEntity().level() instanceof ServerLevelAccessor sla ? sla : null;
            }
        }

        public static class AllowDespawn extends MobSpawnEvent {
            public AllowDespawn(Mob mob) { super(mob); }
        }
    }

    public static class ArmorHurtEvent extends LivingEvent implements ICancellableEvent {
        public ArmorHurtEvent(LivingEntity entity) { super(entity); }
        public static final class ArmorEntry {
            public ItemStack armorItemStack = ItemStack.EMPTY;
            public float newDamage;
        }
    }

    public static class PlayerEvent extends LivingEvent {
        public PlayerEvent(Player player) { super(player); }
        @Override public Player getEntity() { return (Player) super.getEntity(); }

        public static class Clone extends PlayerEvent {
            private final Player original;
            private final boolean wasDeath;
            public Clone(Player newPlayer, Player original, boolean wasDeath) { super(newPlayer); this.original = original; this.wasDeath = wasDeath; }
            public Player getOriginal() { return original; }
            public boolean isWasDeath() { return wasDeath; }
        }

        public static class ItemCraftedEvent extends PlayerEvent {
            private final ItemStack crafting;
            public ItemCraftedEvent(Player player, ItemStack crafting) { super(player); this.crafting = crafting; }
            public ItemStack getCrafting() { return crafting; }
        }

        public static class PlayerLoggedInEvent extends PlayerEvent { public PlayerLoggedInEvent(Player p) { super(p); } }
        public static class PlayerLoggedOutEvent extends PlayerEvent { public PlayerLoggedOutEvent(Player p) { super(p); } }
        public static class PlayerRespawnEvent extends PlayerEvent {
            private final boolean endConquered;
            public PlayerRespawnEvent(Player p, boolean endConquered) { super(p); this.endConquered = endConquered; }
            public boolean isEndConquered() { return endConquered; }
        }
        public static class PlayerChangeGameModeEvent extends PlayerEvent implements ICancellableEvent {
            private final GameType currentGameMode;
            private GameType newGameMode;
            public PlayerChangeGameModeEvent(Player p, GameType cur, GameType next) { super(p); this.currentGameMode = cur; this.newGameMode = next; }
            public GameType getCurrentGameMode() { return currentGameMode; }
            public GameType getNewGameMode() { return newGameMode; }
        }
        public static class HarvestCheck extends PlayerEvent {
            private final BlockState targetBlock;
            private boolean success;
            public HarvestCheck(Player p, BlockState state, boolean success) { super(p); this.targetBlock = state; this.success = success; }
            public BlockState getTargetBlock() { return targetBlock; }
            public boolean canHarvest() { return success; }
            public void setCanHarvest(boolean s) { this.success = s; }
        }
        public static class BreakSpeed extends PlayerEvent implements ICancellableEvent {
            private final BlockState state;
            private final float originalSpeed;
            private float newSpeed;
            public BreakSpeed(Player p, BlockState state, float speed) { super(p); this.state = state; this.originalSpeed = speed; this.newSpeed = speed; }
            public BlockState getState() { return state; }
            public float getOriginalSpeed() { return originalSpeed; }
            public float getNewSpeed() { return newSpeed; }
            public void setNewSpeed(float speed) { this.newSpeed = speed; }
        }
    }

    public static class AttackEntityEvent extends PlayerEvent implements ICancellableEvent {
        private final Entity target;
        public AttackEntityEvent(Player player, Entity target) { super(player); this.target = target; }
        public Entity getTarget() { return target; }
    }

    public static class CriticalHitEvent extends PlayerEvent {
        private final Entity target;
        private float damageModifier;
        private boolean isCriticalHit;
        public CriticalHitEvent(Player p, Entity target, float mod, boolean crit) {
            super(p); this.target = target; this.damageModifier = mod; this.isCriticalHit = crit;
        }
        public Entity getTarget() { return target; }
        public float getDamageModifier() { return damageModifier; }
        public void setDamageModifier(float m) { this.damageModifier = m; }
        public boolean isCriticalHit() { return isCriticalHit; }
        public void setCriticalHit(boolean c) { this.isCriticalHit = c; }
    }

    public static class PlayerInteractEvent extends PlayerEvent {
        private final InteractionHand hand;
        private final BlockPos pos;
        private final Direction face;
        private InteractionResult cancellationResult = InteractionResult.PASS;

        public PlayerInteractEvent(Player player, InteractionHand hand, BlockPos pos, Direction face) {
            super(player); this.hand = hand; this.pos = pos; this.face = face;
        }

        public InteractionHand getHand() { return hand; }
        public ItemStack getItemStack() { return getEntity() != null ? getEntity().getItemInHand(hand) : ItemStack.EMPTY; }
        public BlockPos getPos() { return pos; }
        public Direction getFace() { return face; }
        public Level getLevel() { return getEntity() != null ? getEntity().level() : null; }
        public InteractionResult getCancellationResult() { return cancellationResult; }
        public void setCancellationResult(InteractionResult r) { this.cancellationResult = r; }

        public static class EntityInteract extends PlayerInteractEvent implements ICancellableEvent {
            private final Entity target;
            public EntityInteract(Player p, InteractionHand h, Entity target) { super(p, h, target.blockPosition(), null); this.target = target; }
            public Entity getTarget() { return target; }
        }
        public static class EntityInteractSpecific extends PlayerInteractEvent implements ICancellableEvent {
            private final Entity target;
            private final Vec3 localPos;
            public EntityInteractSpecific(Player p, InteractionHand h, Entity t, Vec3 local) { super(p, h, t.blockPosition(), null); this.target = t; this.localPos = local; }
            public Entity getTarget() { return target; }
            public Vec3 getLocalPos() { return localPos; }
        }
        public static class LeftClickBlock extends PlayerInteractEvent implements ICancellableEvent {
            public LeftClickBlock(Player p, BlockPos pos, Direction face) { super(p, InteractionHand.MAIN_HAND, pos, face); }
        }
        public static class LeftClickEmpty extends PlayerInteractEvent {
            public LeftClickEmpty(Player p) { super(p, InteractionHand.MAIN_HAND, p.blockPosition(), null); }
        }
        public static class RightClickBlock extends PlayerInteractEvent implements ICancellableEvent {
            public RightClickBlock(Player p, InteractionHand h, BlockPos pos, Direction face) { super(p, h, pos, face); }
            public net.minecraft.world.phys.BlockHitResult getHitVec() {
                BlockPos bp = getPos() != null ? getPos() : BlockPos.ZERO;
                Direction dir = getFace() != null ? getFace() : Direction.UP;
                return new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(bp), dir, bp, false);
            }
        }
        public static class RightClickItem extends PlayerInteractEvent implements ICancellableEvent {
            public RightClickItem(Player p, InteractionHand h) { super(p, h, p.blockPosition(), null); }
        }
        public static class RightClickEmpty extends PlayerInteractEvent {
            public RightClickEmpty(Player p, InteractionHand h) { super(p, h, p != null ? p.blockPosition() : BlockPos.ZERO, null); }
        }
    }

    public static class PlayerContainerEvent extends PlayerEvent {
        private final AbstractContainerMenu container;
        public PlayerContainerEvent(Player p, AbstractContainerMenu c) { super(p); this.container = c; }
        public AbstractContainerMenu getContainer() { return container; }
        public static class Open extends PlayerContainerEvent { public Open(Player p, AbstractContainerMenu c) { super(p, c); } }
    }

    public static class PlayerWakeUpEvent extends PlayerEvent { public PlayerWakeUpEvent(Player p) { super(p); } }
    public static class PlayerFlyableFallEvent extends PlayerEvent {
        private float distance, multiplier;
        public PlayerFlyableFallEvent(Player p, float d, float m) { super(p); this.distance = d; this.multiplier = m; }
        public float getDistance() { return distance; }
        public float getMultiplier() { return multiplier; }
    }
    public static class CanContinueSleepingEvent extends PlayerEvent { public CanContinueSleepingEvent(Player p) { super(p); } }
    public static class CanPlayerSleepEvent extends PlayerEvent { public CanPlayerSleepEvent(Player p) { super(p); } }

    public static class PlayerSpawnPhantomsEvent extends PlayerEvent {
        private Result result = Result.DEFAULT;
        public PlayerSpawnPhantomsEvent(Player p) { super(p); }
        public void setResult(Result r) { this.result = r; }
        public Result getSpawnResult() { return result; }
        public enum Result { ALLOW, DEFAULT, DENY }
    }

    public static final class ItemEntityPickupEvent {
        public static class Pre extends PlayerEvent {
            private final ItemEntity itemEntity;
            public Pre(Player p, ItemEntity item) { super(p); this.itemEntity = item; }
            public ItemEntity getItemEntity() { return itemEntity; }
        }
    }

    public static class ItemTooltipEvent extends Event {
        private final ItemStack itemStack;
        private final List<Component> toolTip;
        private final TooltipFlag flags;
        private final Player entity;
        public ItemTooltipEvent(ItemStack stack, Player player, List<Component> list, TooltipFlag flags) {
            this.itemStack = stack; this.entity = player; this.toolTip = list; this.flags = flags;
        }
        public ItemStack getItemStack() { return itemStack; }
        public List<Component> getToolTip() { return toolTip; }
        public TooltipFlag getFlags() { return flags; }
        public Player getEntity() { return entity; }
    }

    public static final class AdvancementEvent {
        public static class AdvancementEarnEvent extends PlayerEvent {
            private final AdvancementHolder advancement;
            public AdvancementEarnEvent(Player p, AdvancementHolder adv) { super(p); this.advancement = adv; }
            public AdvancementHolder getAdvancement() { return advancement; }
        }
    }

    public static class BlockEvent extends Event {
        private final LevelAccessor level;
        private final BlockPos pos;
        private final BlockState state;
        public BlockEvent(LevelAccessor level, BlockPos pos, BlockState state) { this.level = level; this.pos = pos; this.state = state; }
        public LevelAccessor getLevel() { return level; }
        public BlockPos getPos() { return pos; }
        public BlockState getState() { return state; }

        public static class EntityPlaceEvent extends BlockEvent implements ICancellableEvent {
            private final Entity entity;
            public EntityPlaceEvent(LevelAccessor l, BlockPos p, BlockState s, Entity e) { super(l, p, s); this.entity = e; }
            public Entity getEntity() { return entity; }
        }

        public static class EntityMultiPlaceEvent extends EntityPlaceEvent {
            public EntityMultiPlaceEvent(LevelAccessor l, BlockPos p, BlockState s, Entity e) { super(l, p, s, e); }
        }
    }

    public static class BreakBlockEvent extends BlockEvent implements ICancellableEvent {
        private final Player player;
        public BreakBlockEvent(Level l, BlockPos p, BlockState s, Player player) { super(l, p, s); this.player = player; }
        public Player getPlayer() { return player; }
    }

    public static final class ExplosionEvent {
        public static class Detonate extends Event {
            private final Level level;
            private final Explosion explosion;
            private final List<Entity> entityList;
            public Detonate(Level l, Explosion e, List<Entity> list) { this.level = l; this.explosion = e; this.entityList = list; }
            public Level getLevel() { return level; }
            public Explosion getExplosion() { return explosion; }
            public List<Entity> getAffectedEntities() { return entityList; }
        }
    }

    public static class GameRuleChangedEvent extends Event {
        private final GameRule<?> gameRule;
        public GameRuleChangedEvent(GameRule<?> rule) { this.gameRule = rule; }
        public GameRule<?> getGameRule() { return gameRule; }
    }

    public static class LevelEvent extends Event {
        private final LevelAccessor level;
        public LevelEvent(LevelAccessor level) { this.level = level; }
        public LevelAccessor getLevel() { return level; }
        public static class Load extends LevelEvent { public Load(LevelAccessor l) { super(l); } }
        public static class Unload extends LevelEvent { public Unload(LevelAccessor l) { super(l); } }
        public static class PotentialSpawns extends LevelEvent implements ICancellableEvent {
            public PotentialSpawns(LevelAccessor l) { super(l); }
        }
    }

    public static class SleepFinishedTimeEvent extends LevelEvent {
        private long newTime;
        public SleepFinishedTimeEvent(ServerLevel l, long t) { super(l); this.newTime = t; }
        public long getNewTime() { return newTime; }
        public void setTimeAddition(long time) { this.newTime = time; }
    }

    public static class AnvilUpdateEvent extends Event implements ICancellableEvent {
        private final ItemStack left, right;
        private ItemStack output = ItemStack.EMPTY;
        private int cost, materialCost;
        public AnvilUpdateEvent(ItemStack left, ItemStack right) { this.left = left; this.right = right; }
        public ItemStack getLeft() { return left; }
        public ItemStack getRight() { return right; }
        public ItemStack getOutput() { return output; }
        public void setOutput(ItemStack output) { this.output = output; }
        public int getCost() { return cost; }
        public void setCost(int cost) { this.cost = cost; }
        public int getMaterialCost() { return materialCost; }
        public void setMaterialCost(int materialCost) { this.materialCost = materialCost; }
    }

    public static class GrindstoneEvent extends Event {
        public static class OnPlaceItem extends GrindstoneEvent implements ICancellableEvent {
            private final ItemStack top, bottom;
            private ItemStack output = ItemStack.EMPTY;
            public OnPlaceItem(ItemStack top, ItemStack bottom) { this.top = top; this.bottom = bottom; }
            public ItemStack getTopItem() { return top; }
            public ItemStack getBottomItem() { return bottom; }
            public ItemStack getOutput() { return output; }
            public void setOutput(ItemStack out) { this.output = out; }
        }
        public static class OnTakeItem extends GrindstoneEvent implements ICancellableEvent {
            public OnTakeItem() {}
        }
    }

    public static class PlayerTickEvent extends Event {
        private final Player player;
        public PlayerTickEvent(Player player) { this.player = player; }
        public Player getEntity() { return player; }
        public static class Pre extends PlayerTickEvent { public Pre(Player p) { super(p); } }
        public static class Post extends PlayerTickEvent { public Post(Player p) { super(p); } }
    }

    public static class ServerTickEvent extends Event {
        private final MinecraftServer server;
        public ServerTickEvent(MinecraftServer server) { this.server = server; }
        public MinecraftServer getServer() { return server; }
        public static class Pre extends ServerTickEvent { public Pre(MinecraftServer s) { super(s); } }
        public static class Post extends ServerTickEvent { public Post(MinecraftServer s) { super(s); } }
    }

    public static class EntityTickEvent extends Event {
        private final Entity entity;
        public EntityTickEvent(Entity e) { this.entity = e; }
        public Entity getEntity() { return entity; }
        public static class Post extends EntityTickEvent { public Post(Entity e) { super(e); } }
    }

    public static class LevelTickEvent extends Event {
        private final Level level;
        public LevelTickEvent(Level l) { this.level = l; }
        public Level getLevel() { return level; }
        public static class Post extends LevelTickEvent { public Post(Level l) { super(l); } }
    }

    public static class ServerLifecycleEvent extends Event {
        private final MinecraftServer server;
        public ServerLifecycleEvent(MinecraftServer s) { this.server = s; }
        public MinecraftServer getServer() { return server; }
    }
    public static class ServerAboutToStartEvent extends ServerLifecycleEvent {
        public ServerAboutToStartEvent(MinecraftServer s) { super(s); }
    }
    public static class ServerStartingEvent extends ServerLifecycleEvent {
        public ServerStartingEvent(MinecraftServer s) { super(s); }
    }
    public static class ServerStartedEvent extends ServerLifecycleEvent {
        public ServerStartedEvent(MinecraftServer s) { super(s); }
    }
    public static class ServerStoppingEvent extends ServerLifecycleEvent {
        public ServerStoppingEvent(MinecraftServer s) { super(s); }
    }
    public static class ServerStoppedEvent extends ServerLifecycleEvent {
        public ServerStoppedEvent(MinecraftServer s) { super(s); }
    }

    public static class OnDatapackSyncEvent extends Event {
        private final net.minecraft.server.players.PlayerList playerList;
        private final ServerPlayer player;

        public OnDatapackSyncEvent() {
            this(null, null);
        }

        public OnDatapackSyncEvent(net.minecraft.server.players.PlayerList playerList, ServerPlayer player) {
            this.playerList = playerList;
            this.player = player;
        }

        public ServerPlayer getPlayer() { return player; }
        public net.minecraft.server.players.PlayerList getPlayerList() { return playerList; }

        public java.util.stream.Stream<ServerPlayer> getRelevantPlayers() {
            if (player != null) {
                return java.util.stream.Stream.of(player);
            }
            return playerList != null
                    ? playerList.getPlayers().stream()
                    : java.util.stream.Stream.empty();
        }
    }

    public static class TagsUpdatedEvent extends Event {}

    public static class AddReloadListenerEvent extends Event {
        public void addListener(Object listener) {
            io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.registerFabricReloadListener(
                    net.minecraft.server.packs.PackType.SERVER_DATA,
                    null,
                    listener
            );
        }
        public void addListener(net.minecraft.server.packs.resources.PreparableReloadListener listener) {
            addListener((Object) listener);
        }
    }

    public static class AddServerReloadListenersEvent extends Event {
        public void addListener(Object id, Object listener) {
            io.github.mcbridge.shim.mc.LegacyWorldgenAndDataBridge.registerFabricReloadListener(
                    net.minecraft.server.packs.PackType.SERVER_DATA,
                    id instanceof net.minecraft.resources.Identifier ident ? ident : null,
                    listener
            );
        }
        public void addListener(
                net.minecraft.resources.Identifier id,
                net.minecraft.server.packs.resources.PreparableReloadListener listener
        ) {
            addListener((Object) id, (Object) listener);
        }
    }

    public static class RegisterCommandsEvent extends Event {
        private final Object dispatcher;
        public RegisterCommandsEvent(Object dispatcher) { this.dispatcher = dispatcher; }
        @SuppressWarnings("unchecked")
        public com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack> getDispatcher() {
            return (com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack>) dispatcher;
        }
        public net.minecraft.commands.CommandBuildContext getBuildContext() { return null; }
    }

    public static class NameFormat extends PlayerEvent {
        private final Component username;
        private Component displayname;
        public NameFormat(Player player, Component username) { super(player); this.username = username; this.displayname = username; }
        public Component getUsername() { return username; }
        public Component getDisplayname() { return displayname; }
        public void setDisplayname(Component name) { this.displayname = name; }
    }

    public static class PlayerChangedDimensionEvent extends PlayerEvent {
        private final net.minecraft.resources.ResourceKey<Level> from, to;
        @SuppressWarnings("unchecked")
        public PlayerChangedDimensionEvent(Player player, Object from, Object to) {
            super(player);
            this.from = from instanceof net.minecraft.resources.ResourceKey<?> rk ? (net.minecraft.resources.ResourceKey<Level>) rk : Level.OVERWORLD;
            this.to = to instanceof net.minecraft.resources.ResourceKey<?> rk ? (net.minecraft.resources.ResourceKey<Level>) rk : Level.OVERWORLD;
        }
        public PlayerChangedDimensionEvent(Player player, net.minecraft.resources.ResourceKey<Level> from, net.minecraft.resources.ResourceKey<Level> to) {
            super(player);
            this.from = from != null ? from : Level.OVERWORLD;
            this.to = to != null ? to : Level.OVERWORLD;
        }
        public net.minecraft.resources.ResourceKey<Level> getFrom() { return from; }
        public net.minecraft.resources.ResourceKey<Level> getTo() { return to; }
    }

    public static class AnimalTameEvent extends LivingEvent implements ICancellableEvent {
        private final Player tamer;
        public AnimalTameEvent(net.minecraft.world.entity.animal.Animal animal, Player tamer) { super(animal); this.tamer = tamer; }
        public Player getTamer() { return tamer; }
    }

    public static class BreakEvent extends BlockEvent implements ICancellableEvent {
        private final Player player;
        public BreakEvent(Level level, BlockPos pos, net.minecraft.world.level.block.state.BlockState state, Player player) {
            super(level, pos, state); this.player = player;
        }
        public Player getPlayer() { return player; }
    }

    public static class ChunkEvent extends Event {
        public static class Load extends ChunkEvent {}
        public static class Unload extends ChunkEvent {}
    }

    public static class VillagerTradesEvent extends Event {
        public it.unimi.dsi.fastutil.ints.Int2ObjectMap<java.util.List<Object>> getTrades() {
            return new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<>();
        }
        public net.minecraft.world.entity.npc.villager.VillagerProfession getType() { return null; }
        public java.util.List<Object> getGenericTrades() { return new java.util.ArrayList<>(); }
        public java.util.List<Object> getRareTrades() { return new java.util.ArrayList<>(); }
    }

    public static class FurnaceFuelBurnTimeEvent extends Event implements ICancellableEvent {
        private final ItemStack itemStack;
        private int burnTime;
        public FurnaceFuelBurnTimeEvent(ItemStack stack, int burnTime) { this.itemStack = stack != null ? stack : ItemStack.EMPTY; this.burnTime = burnTime; }
        public ItemStack getItemStack() { return itemStack; }
        public int getBurnTime() { return burnTime; }
        public void setBurnTime(int burnTime) { this.burnTime = burnTime; }
    }

    public static class LivingHurtEvent extends LivingEvent implements ICancellableEvent {
        private final DamageSource source;
        private float amount;
        public LivingHurtEvent(LivingEntity e, DamageSource s, float amount) { super(e); this.source = s; this.amount = amount; }
        public DamageSource getSource() { return source; }
        public float getAmount() { return amount; }
        public void setAmount(float amount) { this.amount = amount; }
    }

    public static class LivingAttackEvent extends LivingEvent implements ICancellableEvent {
        private final DamageSource source;
        private final float amount;
        public LivingAttackEvent(LivingEntity e, DamageSource s, float amount) { super(e); this.source = s; this.amount = amount; }
        public DamageSource getSource() { return source; }
        public float getAmount() { return amount; }
    }

    public static class LivingHealEvent extends LivingEvent implements ICancellableEvent {
        private float amount;
        public LivingHealEvent(LivingEntity e, float amount) { super(e); this.amount = amount; }
        public float getAmount() { return amount; }
        public void setAmount(float amount) { this.amount = amount; }
    }

    public static class LivingDropsEvent extends LivingEvent implements ICancellableEvent {
        private final DamageSource source;
        private final java.util.Collection<ItemEntity> drops = new java.util.ArrayList<>();
        public LivingDropsEvent(LivingEntity e, DamageSource s) { super(e); this.source = s; }
        public DamageSource getSource() { return source; }
        public java.util.Collection<ItemEntity> getDrops() { return drops; }
    }

    public static class LootingLevelEvent extends LivingEvent {
        private final DamageSource damageSource;
        private int lootingLevel;
        public LootingLevelEvent(LivingEntity e, DamageSource src, int level) { super(e); this.damageSource = src; this.lootingLevel = level; }
        public DamageSource getDamageSource() { return damageSource; }
        public int getLootingLevel() { return lootingLevel; }
        public void setLootingLevel(int level) { this.lootingLevel = level; }
    }

    public static class ItemFishedEvent extends PlayerEvent implements ICancellableEvent {
        private final java.util.List<ItemStack> drops = new java.util.ArrayList<>();
        public ItemFishedEvent(Player p) { super(p); }
        public java.util.List<ItemStack> getDrops() { return drops; }
    }

    public static class ItemExpireEvent extends EntityEvent implements ICancellableEvent {
        private int extraLife;
        public ItemExpireEvent(ItemEntity entity, int extraLife) { super(entity); this.extraLife = extraLife; }
        @Override public ItemEntity getEntity() { return (ItemEntity) super.getEntity(); }
        public int getExtraLife() { return extraLife; }
        public void setExtraLife(int extraLife) { this.extraLife = extraLife; }
    }

    public static class EntityStruckByLightningEvent extends EntityEvent implements ICancellableEvent {
        public EntityStruckByLightningEvent(Entity entity) { super(entity); }
    }

    public static class VanillaGameEvent extends Event implements ICancellableEvent {
        private final Level level;
        private final Entity cause;
        public VanillaGameEvent(Level level, Entity cause) { this.level = level; this.cause = cause; }
        public Level getLevel() { return level; }
        public Entity getCause() { return cause; }
    }

    public static class AttachCapabilitiesEvent<T> extends Event {
        private final T obj;
        public AttachCapabilitiesEvent(T obj) { this.obj = obj; }
        public T getObject() { return obj; }
        public void addCapability(net.minecraft.resources.Identifier key, Object cap) {}
        public void addListener(Runnable listener) {}
    }

    public static class TickEvent extends Event {
        public enum Phase { START, END }
        public enum Type { WORLD, PLAYER, CLIENT, SERVER, RENDER }
        public Phase phase = Phase.START;
        public final Type type = Type.WORLD;

        public static class ClientTickEvent extends TickEvent {}
        public static class ServerTickEvent extends TickEvent {
            public MinecraftServer getServer() { return null; }
        }
        public static class LevelTickEvent extends TickEvent {
            public Level level;
            public Level getLevel() { return level; }
        }
        public static class PlayerTickEvent extends TickEvent {
            public Player player;
            public Player getPlayer() { return player; }
        }
    }

    public static class ItemTossEvent extends EntityEvent implements ICancellableEvent {
        private final net.minecraft.world.entity.item.ItemEntity entity;
        private final Player player;

        public ItemTossEvent(net.minecraft.world.entity.item.ItemEntity entity, Player player) {
            super(entity);
            this.entity = entity;
            this.player = player;
        }

        @Override
        public net.minecraft.world.entity.item.ItemEntity getEntity() {
            return entity;
        }

        public Player getPlayer() {
            return player;
        }
    }
}
