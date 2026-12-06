package io.github.mcbridge.shim.mc;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/** Bridges pre-26.3 entity classes, AI goals, and method signatures onto MC 26.3 equivalents. */
public final class LegacyEntityBridge {

    private LegacyEntityBridge() {}

    /**
     * Backport of the removed {@code AABB.INFINITE} constant.
     * Mods return it from {@code getRenderBoundingBox}; EntityCulling then compares it against frusta.
     */
    public static final AABB INFINITE = new AABB(
            Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY,
            Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY
    );

    public static final java.util.concurrent.atomic.AtomicInteger ENTITY_COUNTER =
            new java.util.concurrent.atomic.AtomicInteger(100_000_000);

    /** Bridges 3-argument {@code LivingEntity.knockback(strength, x, z)} to 26.3's 5-argument form. */
    public static void knockback(LivingEntity entity, double strength, double x, double z) {
        if (entity == null) {
            return;
        }
        entity.knockback(strength, x, z, entity.damageSources().generic(), 0.0F);
    }

    /** Backport for removed pre-26.3 {@code net.minecraft.world.entity.animal.FlyingAnimal}. */
    public interface FlyingAnimal {
        boolean isFlying();
    }

    /** Backport for removed pre-26.3 {@code net.minecraft.world.entity.PowerableMob}. */
    public interface PowerableMob {
        boolean isPowered();
    }

    /** Backport for {@code net.minecraft.world.entity.ai.goal.TryFindWaterGoal}. */
    public static class TryFindWaterGoal extends Goal {
        protected final PathfinderMob mob;

        public TryFindWaterGoal(PathfinderMob mob) {
            this.mob = mob;
        }

        @Override
        public boolean canUse() {
            return mob != null && mob.onGround();
        }
    }

    /** Backport for {@code net.minecraft.world.entity.ai.goal.FollowBoatGoal}. */
    public static class FollowBoatGoal extends Goal {
        protected final PathfinderMob mob;

        public FollowBoatGoal(PathfinderMob mob) {
            this.mob = mob;
        }

        @Override
        public boolean canUse() {
            return false;
        }
    }

    /** Backport for {@code net.minecraft.core.dispenser.AbstractProjectileDispenseBehavior}. */
    public static abstract class AbstractProjectileDispenseBehavior extends net.minecraft.core.dispenser.DefaultDispenseItemBehavior {
        public AbstractProjectileDispenseBehavior() {}

        @Override
        protected ItemStack execute(net.minecraft.core.dispenser.BlockSource source, ItemStack stack) {
            net.minecraft.server.level.ServerLevel level = source.level();
            net.minecraft.core.Position pos = net.minecraft.world.level.block.DispenserBlock.getDispensePosition(source);
            net.minecraft.core.Direction dir = source.state().getValue(net.minecraft.world.level.block.DispenserBlock.FACING);
            Projectile projectile = getProjectile(level, pos, stack);
            if (projectile != null) {
                Projectile.spawnProjectileUsingShoot(
                        projectile, level, stack,
                        dir.getStepX(), dir.getStepY() + 0.1F, dir.getStepZ(),
                        getPower(), getUncertainty()
                );
            }
            stack.shrink(1);
            return stack;
        }

        protected abstract Projectile getProjectile(Level level, net.minecraft.core.Position position, ItemStack stack);

        protected float getUncertainty() {
            return 6.0F;
        }

        protected float getPower() {
            return 1.1F;
        }
    }

    /** NeoForge/Fabric overload of {@code ProjectileUtil.getWeaponHoldingHand(LivingEntity, Predicate)}. */
    public static net.minecraft.world.InteractionHand getWeaponHoldingHand(
            LivingEntity entity,
            java.util.function.Predicate<net.minecraft.world.item.Item> itemPredicate
    ) {
        if (entity == null || itemPredicate == null) {
            return net.minecraft.world.InteractionHand.MAIN_HAND;
        }
        return itemPredicate.test(entity.getMainHandItem().getItem())
                ? net.minecraft.world.InteractionHand.MAIN_HAND
                : net.minecraft.world.InteractionHand.OFF_HAND;
    }

    /** Backport for pre-26.3 {@code GoalSelector.getRunningGoals()}. */
    public static java.util.stream.Stream<net.minecraft.world.entity.ai.goal.WrappedGoal> getRunningGoals(
            net.minecraft.world.entity.ai.goal.GoalSelector selector
    ) {
        if (selector == null) {
            return java.util.stream.Stream.empty();
        }
        return selector.getAvailableGoals().stream().filter(net.minecraft.world.entity.ai.goal.WrappedGoal::isRunning);
    }

    /** Bridge for Vampirism's injected {@code TargetGoal.vampirism$ignoreLineOfSight()}. */
    public static void ignoreTargetGoalLineOfSight(net.minecraft.world.entity.ai.goal.target.TargetGoal goal) {
        if (goal != null) {
            goal.mustSee = false;
        }
    }

    /** Converts legacy {@code Predicate<LivingEntity>} target filters to MC 26.3 {@code TargetingConditions.Selector}. */
    public static net.minecraft.world.entity.ai.targeting.TargetingConditions.Selector toTargetSelector(
            java.util.function.Predicate<LivingEntity> predicate
    ) {
        return predicate == null ? null : (entity, level) -> predicate.test(entity);
    }

    /** Factory for 5-arg legacy {@code FollowOwnerGoal(tamable, speed, startDist, stopDist, canFly)}. */
    public static net.minecraft.world.entity.ai.goal.FollowOwnerGoal createFollowOwnerGoal(
            net.minecraft.world.entity.TamableAnimal tamable,
            double speedModifier,
            float startDistance,
            float stopDistance,
            boolean canFly
    ) {
        return new net.minecraft.world.entity.ai.goal.FollowOwnerGoal(tamable, speedModifier, startDistance, stopDistance);
    }

    /** Factory for legacy {@code NonTameRandomTargetGoal} taking {@code Predicate<LivingEntity>}. */
    public static <T extends LivingEntity> net.minecraft.world.entity.ai.goal.target.NonTameRandomTargetGoal<T> createNonTameRandomTargetGoal(
            net.minecraft.world.entity.TamableAnimal tamable,
            Class<T> targetType,
            boolean mustSee,
            java.util.function.Predicate<LivingEntity> targetPredicate
    ) {
        return new net.minecraft.world.entity.ai.goal.target.NonTameRandomTargetGoal<>(
                tamable, targetType, mustSee, toTargetSelector(targetPredicate)
        );
    }

    /**
     * Superclass adapter matching NeoForge's widened {@code RangedCrossbowAttackGoal<T extends Mob>}
     * so subclasses such as Vampirism's {@code RangedHunterCrossbowAttackGoal} (using {@code PathfinderMob})
     * resolve {@code <init>(Mob, double, float)} and protected fields identically.
     */
    public static class LegacyRangedCrossbowAttackGoal<T extends net.minecraft.world.entity.Mob> extends Goal {
        public static final net.minecraft.util.valueproviders.UniformInt PATHFINDING_DELAY_RANGE =
                net.minecraft.util.TimeUtil.rangeOfSeconds(1, 2);
        protected final T mob;
        protected net.minecraft.world.entity.ai.goal.RangedCrossbowAttackGoal.CrossbowState crossbowState =
                net.minecraft.world.entity.ai.goal.RangedCrossbowAttackGoal.CrossbowState.UNCHARGED;
        protected final double speedModifier;
        protected final float attackRadiusSqr;
        protected int seeTime;
        protected int attackDelay;
        protected int updatePathDelay;

        public LegacyRangedCrossbowAttackGoal(T mob, double speedModifier, float attackRadius) {
            this.mob = mob;
            this.speedModifier = speedModifier;
            this.attackRadiusSqr = attackRadius * attackRadius;
            this.setFlags(java.util.EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @SuppressWarnings("unchecked")
        public LegacyRangedCrossbowAttackGoal(
                net.minecraft.world.entity.monster.Monster mob,
                double speedModifier,
                float attackRadius
        ) {
            this((T) mob, speedModifier, attackRadius);
        }

        @Override
        public boolean canUse() {
            return this.isValidTarget() && this.isHoldingCrossbow();
        }

        protected boolean isHoldingCrossbow() {
            return this.mob != null && this.mob.isHolding(stack ->
                    stack.getItem() instanceof net.minecraft.world.item.CrossbowItem
                            || stack.getItem() instanceof net.minecraft.world.item.ProjectileWeaponItem);
        }

        @Override
        public boolean canContinueToUse() {
            return this.isValidTarget()
                    && (this.canUse() || (this.mob != null && !this.mob.getNavigation().isDone()))
                    && this.isHoldingCrossbow();
        }

        protected boolean isValidTarget() {
            return this.mob != null && this.mob.getTarget() != null && this.mob.getTarget().isAlive();
        }

        @Override
        public void stop() {
            super.stop();
            if (this.mob == null) {
                return;
            }
            this.mob.setAggressive(false);
            this.mob.setTarget(null);
            this.seeTime = 0;
            if (this.mob.isUsingItem()) {
                this.mob.stopUsingItem();
                if (this.mob instanceof net.minecraft.world.entity.monster.CrossbowAttackMob cam) {
                    cam.setChargingCrossbow(false);
                }
                this.mob.getUseItem().set(
                        net.minecraft.core.component.DataComponents.CHARGED_PROJECTILES,
                        net.minecraft.world.item.component.ChargedProjectiles.EMPTY
                );
            }
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        protected boolean canRun() {
            return this.crossbowState == net.minecraft.world.entity.ai.goal.RangedCrossbowAttackGoal.CrossbowState.UNCHARGED;
        }

        @Override
        public void tick() {
            if (this.mob == null) {
                return;
            }
            LivingEntity target = this.mob.getTarget();
            if (target == null) {
                return;
            }
            boolean hasLineOfSight = this.mob.getSensing().hasLineOfSight(target);
            boolean sawTarget = this.seeTime > 0;
            if (hasLineOfSight != sawTarget) {
                this.seeTime = 0;
            }
            if (hasLineOfSight) {
                this.seeTime++;
            } else {
                this.seeTime--;
            }

            double distSqr = this.mob.distanceToSqr(target);
            boolean shouldMove = (distSqr > (double) this.attackRadiusSqr || this.seeTime < 5) && this.attackDelay == 0;
            if (shouldMove) {
                this.updatePathDelay--;
                if (this.updatePathDelay <= 0) {
                    this.mob.getNavigation().moveTo(
                            target,
                            this.canRun() ? this.speedModifier : this.speedModifier * 0.5D
                    );
                    this.updatePathDelay = PATHFINDING_DELAY_RANGE.sample(this.mob.getRandom());
                }
            } else {
                this.updatePathDelay = 0;
                this.mob.getNavigation().stop();
            }

            this.mob.getLookControl().setLookAt(target, 30.0F, 30.0F);
            if (this.crossbowState == net.minecraft.world.entity.ai.goal.RangedCrossbowAttackGoal.CrossbowState.UNCHARGED) {
                if (!shouldMove) {
                    this.mob.startUsingItem(getWeaponHoldingHand(this.mob, item ->
                            item instanceof net.minecraft.world.item.CrossbowItem
                                    || item instanceof net.minecraft.world.item.ProjectileWeaponItem));
                    this.crossbowState = net.minecraft.world.entity.ai.goal.RangedCrossbowAttackGoal.CrossbowState.CHARGING;
                    if (this.mob instanceof net.minecraft.world.entity.monster.CrossbowAttackMob cam) {
                        cam.setChargingCrossbow(true);
                    }
                }
            } else if (this.crossbowState == net.minecraft.world.entity.ai.goal.RangedCrossbowAttackGoal.CrossbowState.CHARGING) {
                if (!this.mob.isUsingItem()) {
                    this.crossbowState = net.minecraft.world.entity.ai.goal.RangedCrossbowAttackGoal.CrossbowState.UNCHARGED;
                }
                int usedTicks = this.mob.getTicksUsingItem();
                ItemStack useItem = this.mob.getUseItem();
                if (usedTicks >= net.minecraft.world.item.CrossbowItem.getChargeDuration(useItem, this.mob)) {
                    this.mob.releaseUsingItem();
                    this.crossbowState = net.minecraft.world.entity.ai.goal.RangedCrossbowAttackGoal.CrossbowState.CHARGED;
                    this.attackDelay = 20 + this.mob.getRandom().nextInt(20);
                    if (this.mob instanceof net.minecraft.world.entity.monster.CrossbowAttackMob cam) {
                        cam.setChargingCrossbow(false);
                    }
                }
            } else if (this.crossbowState == net.minecraft.world.entity.ai.goal.RangedCrossbowAttackGoal.CrossbowState.CHARGED) {
                this.attackDelay--;
                if (this.attackDelay == 0) {
                    this.crossbowState = net.minecraft.world.entity.ai.goal.RangedCrossbowAttackGoal.CrossbowState.READY_TO_ATTACK;
                }
            } else if (this.crossbowState == net.minecraft.world.entity.ai.goal.RangedCrossbowAttackGoal.CrossbowState.READY_TO_ATTACK) {
                if (hasLineOfSight) {
                    if (this.mob instanceof net.minecraft.world.entity.monster.RangedAttackMob ram) {
                        ram.performRangedAttack(target, 1.0F);
                    }
                    this.crossbowState = net.minecraft.world.entity.ai.goal.RangedCrossbowAttackGoal.CrossbowState.UNCHARGED;
                }
            }
        }
    }

    /** Superclass adapter accepting legacy 5-arg {@code FollowOwnerGoal} constructors. */
    public static class LegacyFollowOwnerGoal extends net.minecraft.world.entity.ai.goal.FollowOwnerGoal {
        public LegacyFollowOwnerGoal(
                net.minecraft.world.entity.TamableAnimal tamable,
                double speedModifier,
                float startDistance,
                float stopDistance
        ) {
            super(tamable, speedModifier, startDistance, stopDistance);
        }

        public LegacyFollowOwnerGoal(
                net.minecraft.world.entity.TamableAnimal tamable,
                double speedModifier,
                float startDistance,
                float stopDistance,
                boolean canFly
        ) {
            super(tamable, speedModifier, startDistance, stopDistance);
        }
    }

    /** Superclass adapter accepting legacy {@code Ingredient}-based {@code TemptGoal} constructors. */
    public static class LegacyTemptGoal extends net.minecraft.world.entity.ai.goal.TemptGoal {
        public LegacyTemptGoal(
                PathfinderMob mob,
                double speedModifier,
                java.util.function.Predicate<ItemStack> items,
                boolean canScare
        ) {
            super(mob, speedModifier, items, canScare);
        }

        public LegacyTemptGoal(
                PathfinderMob mob,
                double speedModifier,
                java.util.function.Predicate<ItemStack> items,
                boolean canScare,
                double stopDistance
        ) {
            super(mob, speedModifier, items, canScare, stopDistance);
        }

        public LegacyTemptGoal(
                PathfinderMob mob,
                double speedModifier,
                net.minecraft.world.item.crafting.Ingredient items,
                boolean canScare
        ) {
            super(mob, speedModifier, items != null ? items : stack -> false, canScare);
        }
    }

    /** Superclass adapter restoring legacy {@code MeleeAttackGoal.getAttackReachSqr(LivingEntity)}. */
    public static class LegacyMeleeAttackGoal extends net.minecraft.world.entity.ai.goal.MeleeAttackGoal {
        public LegacyMeleeAttackGoal(
                PathfinderMob mob,
                double speedModifier,
                boolean followingTargetEvenIfNotSeen
        ) {
            super(mob, speedModifier, followingTargetEvenIfNotSeen);
        }

        protected double getAttackReachSqr(LivingEntity attackTarget) {
            return (double) (this.mob.getBbWidth() * 2.0F * this.mob.getBbWidth() * 2.0F
                    + (attackTarget != null ? attackTarget.getBbWidth() : 0.0F));
        }
    }

    /** Superclass adapter accepting both {@code Selector} and legacy {@code Predicate<LivingEntity>} constructors. */
    public static class LegacyNearestAttackableTargetGoal<T extends LivingEntity>
            extends net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal<T> {
        public LegacyNearestAttackableTargetGoal(
                net.minecraft.world.entity.Mob mob,
                Class<T> targetType,
                boolean mustSee
        ) {
            super(mob, targetType, mustSee);
        }

        public LegacyNearestAttackableTargetGoal(
                net.minecraft.world.entity.Mob mob,
                Class<T> targetType,
                boolean mustSee,
                net.minecraft.world.entity.ai.targeting.TargetingConditions.Selector targetPredicate
        ) {
            super(mob, targetType, mustSee, targetPredicate);
        }

        public LegacyNearestAttackableTargetGoal(
                net.minecraft.world.entity.Mob mob,
                Class<T> targetType,
                boolean mustSee,
                boolean mustReach
        ) {
            super(mob, targetType, mustSee, mustReach);
        }

        public LegacyNearestAttackableTargetGoal(
                net.minecraft.world.entity.Mob mob,
                Class<T> targetType,
                int randomInterval,
                boolean mustSee,
                boolean mustReach,
                net.minecraft.world.entity.ai.targeting.TargetingConditions.Selector targetPredicate
        ) {
            super(mob, targetType, randomInterval, mustSee, mustReach, targetPredicate);
        }

        public LegacyNearestAttackableTargetGoal(
                net.minecraft.world.entity.Mob mob,
                Class<T> targetType,
                boolean mustSee,
                java.util.function.Predicate<LivingEntity> targetPredicate
        ) {
            super(mob, targetType, mustSee, toTargetSelector(targetPredicate));
        }

        public LegacyNearestAttackableTargetGoal(
                net.minecraft.world.entity.Mob mob,
                Class<T> targetType,
                int randomInterval,
                boolean mustSee,
                boolean mustReach,
                java.util.function.Predicate<LivingEntity> targetPredicate
        ) {
            super(mob, targetType, randomInterval, mustSee, mustReach, toTargetSelector(targetPredicate));
        }
    }

    /** Superclass adapter accepting legacy {@code Predicate<LivingEntity>} on {@code NonTameRandomTargetGoal}. */
    public static class LegacyNonTameRandomTargetGoal<T extends LivingEntity>
            extends net.minecraft.world.entity.ai.goal.target.NonTameRandomTargetGoal<T> {
        public LegacyNonTameRandomTargetGoal(
                net.minecraft.world.entity.TamableAnimal tamableMob,
                Class<T> targetType,
                boolean mustSee,
                net.minecraft.world.entity.ai.targeting.TargetingConditions.Selector targetPredicate
        ) {
            super(tamableMob, targetType, mustSee, targetPredicate);
        }

        public LegacyNonTameRandomTargetGoal(
                net.minecraft.world.entity.TamableAnimal tamableMob,
                Class<T> targetType,
                boolean mustSee,
                java.util.function.Predicate<LivingEntity> targetPredicate
        ) {
            super(tamableMob, targetType, mustSee, toTargetSelector(targetPredicate));
        }
    }

    /** Backport for legacy {@code FenceGateBlock.openSound} removed in MC 26.3 in favor of {@code type.fenceGateOpen()}. */
    public static net.minecraft.sounds.SoundEvent getFenceGateOpenSound(net.minecraft.world.level.block.FenceGateBlock block) {
        return block != null && block.type != null
                ? block.type.fenceGateOpen()
                : net.minecraft.sounds.SoundEvents.FENCE_GATE_OPEN;
    }

    /** Backport for legacy {@code FenceGateBlock.closeSound} removed in MC 26.3 in favor of {@code type.fenceGateClose()}. */
    public static net.minecraft.sounds.SoundEvent getFenceGateCloseSound(net.minecraft.world.level.block.FenceGateBlock block) {
        return block != null && block.type != null
                ? block.type.fenceGateClose()
                : net.minecraft.sounds.SoundEvents.FENCE_GATE_CLOSE;
    }

    /** Reads {@code AnimationState.startTick} for Vampirism's injected {@code vampirism$startTick()}. */
    public static int getAnimationStartTick(net.minecraft.world.entity.AnimationState state) {
        return state != null ? state.startTick : Integer.MIN_VALUE;
    }

    /** Reads {@code WalkAnimationState.speedOld} for NeoForge's injected {@code oldSpeed()}. */
    public static float getWalkOldSpeed(net.minecraft.world.entity.WalkAnimationState state) {
        return state != null ? state.speedOld : 0.0F;
    }

    /** Sets {@code WalkAnimationState.speedOld} for NeoForge's injected {@code oldSpeed(float)}. */
    public static void setWalkOldSpeed(net.minecraft.world.entity.WalkAnimationState state, float speed) {
        if (state != null) {
            state.speedOld = speed;
        }
    }

    /** Backport for 3-arg {@code ProjectileUtil.getMobArrow(shooter, arrow, velocity)}. */
    public static net.minecraft.world.entity.projectile.arrow.AbstractArrow getMobArrow(
            LivingEntity shooter,
            ItemStack arrow,
            float velocity
    ) {
        return net.minecraft.world.entity.projectile.ProjectileUtil.getMobArrow(shooter, arrow, velocity, null);
    }

    /** Backport for NeoForge's {@code Entity.getClassification(boolean)}. */
    public static net.minecraft.world.entity.MobCategory getMobClassification(Entity entity, boolean forSpawnCount) {
        return entity != null ? entity.getType().getCategory() : net.minecraft.world.entity.MobCategory.MISC;
    }

    /** Backport for NeoForge's {@code Entity.isAddedToLevel()}. */
    public static boolean isAddedToLevel(Entity entity) {
        return entity != null && !entity.isRemoved() && entity.level() != null;
    }

    /** Backport for NeoForge's {@code Entity.revive()}. */
    public static void reviveEntity(Entity entity) {
        if (entity != null) {
            entity.unsetRemoved();
        }
    }

    /** Backport for NeoForge's contextual {@code IBlockExtension.getFriction}. */
    public static float getBlockFriction(
            net.minecraft.world.level.block.Block block,
            net.minecraft.world.level.block.state.BlockState state,
            net.minecraft.world.level.LevelReader level,
            net.minecraft.core.BlockPos pos,
            Entity entity
    ) {
        return block != null ? block.getFriction() : 0.6F;
    }

    /** No-op bridge for NeoForge's {@code Player.refreshDisplayName()}. */
    public static void refreshDisplayName(net.minecraft.world.entity.player.Player player) {
    }

    /** Best-effort bridge for NeoForge's {@code Player.setForcedPose(Pose)}. */
    public static void setForcedPose(
            net.minecraft.world.entity.player.Player player,
            net.minecraft.world.entity.Pose pose
    ) {
        if (player != null && pose != null) {
            player.setPose(pose);
        }
    }

    /** No-op bridge for FactionApi's injected {@code MobEffectInstance.factions$addProperty(Identifier)}. */
    public static void addEffectProperty(
            net.minecraft.world.effect.MobEffectInstance effect,
            net.minecraft.resources.Identifier id
    ) {
    }

    /** Wraps {@code CustomPacketPayload} via Fabric {@code ServerPlayNetworking} when supported by the target client. */
    public static void sendCustomPayload(
            net.minecraft.server.network.ServerGamePacketListenerImpl listener,
            net.minecraft.network.protocol.common.custom.CustomPacketPayload payload
    ) {
        if (listener == null || payload == null) {
            return;
        }
        try {
            if (net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.canSend(listener, payload.type())) {
                listener.send(net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.createClientboundPacket(payload));
            }
        } catch (Throwable ignored) {
            // Unregistered payload type or listener not yet in PLAY phase.
        }
    }

    /** Superclass adapter adding legacy 3-arg {@code Villager(type, level, villagerType)} constructor. */
    public static class LegacyVillager extends net.minecraft.world.entity.npc.villager.Villager {
        public LegacyVillager(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.npc.villager.Villager> type,
                Level level
        ) {
            super(type, level);
        }

        public LegacyVillager(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.npc.villager.Villager> type,
                Level level,
                net.minecraft.resources.ResourceKey<net.minecraft.world.entity.npc.villager.VillagerType> villagerType
        ) {
            super(type, level);
        }
    }

    private record SynchedFrame(
            net.minecraft.network.syncher.SynchedEntityData.Builder builder,
            java.util.Set<Integer> definedIds,
            SynchedFrame previous
    ) {}

    private static final ThreadLocal<SynchedFrame> SYNCHED_FRAME = new ThreadLocal<>();
    private static final ThreadLocal<java.lang.ref.WeakReference<net.minecraft.network.syncher.SynchedEntityData.Builder>>
            LAST_INITIALIZED_BUILDER = new ThreadLocal<>();
    private static final java.util.concurrent.ConcurrentHashMap<Class<?>, java.util.Optional<java.lang.reflect.Method>>
            LEGACY_DEFINE_SYNCHED_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    private static java.util.Optional<java.lang.reflect.Method> findLegacyDefineSynchedMethod(Class<?> entityClass) {
        Class<?> cur = entityClass;
        while (cur != null
                && cur != Entity.class
                && !cur.getName().startsWith("io.github.mcbridge.shim.")
                && !cur.getName().startsWith("net.minecraft.")) {
            try {
                java.lang.reflect.Method m = cur.getDeclaredMethod("defineSynchedData");
                m.setAccessible(true);
                return java.util.Optional.of(m);
            } catch (NoSuchMethodException ignored) {
                cur = cur.getSuperclass();
            } catch (Throwable ignored) {
                return java.util.Optional.empty();
            }
        }
        return java.util.Optional.empty();
    }

    /**
     * Bridges MC 26.3's {@code defineSynchedData(SynchedEntityData.Builder)} back into a legacy
     * {@code defineSynchedData()} override chain without losing parent-defined accessors.
     */
    public static void invokeLegacyDefineSynchedData(
            Entity self,
            net.minecraft.network.syncher.SynchedEntityData.Builder builder
    ) {
        if (self == null || builder == null) {
            return;
        }
        java.lang.ref.WeakReference<net.minecraft.network.syncher.SynchedEntityData.Builder> lastRef =
                LAST_INITIALIZED_BUILDER.get();
        if (lastRef != null && lastRef.get() == builder) {
            return;
        }
        LAST_INITIALIZED_BUILDER.set(new java.lang.ref.WeakReference<>(builder));
        java.util.Optional<java.lang.reflect.Method> methodOpt =
                LEGACY_DEFINE_SYNCHED_CACHE.computeIfAbsent(self.getClass(), LegacyEntityBridge::findLegacyDefineSynchedMethod);
        if (methodOpt.isEmpty()) {
            return;
        }
        SynchedFrame prev = SYNCHED_FRAME.get();
        SYNCHED_FRAME.set(new SynchedFrame(builder, new java.util.HashSet<>(), prev));
        try {
            methodOpt.get().invoke(self);
        } catch (Throwable ignored) {
        } finally {
            if (prev == null) {
                SYNCHED_FRAME.remove();
            } else {
                SYNCHED_FRAME.set(prev);
            }
        }
    }

    /** Intercepts {@code SynchedEntityData.define(accessor, value)} inside legacy {@code defineSynchedData()}. */
    public static <T> void defineSynchedData(
            net.minecraft.network.syncher.SynchedEntityData ignored,
            net.minecraft.network.syncher.EntityDataAccessor<T> accessor,
            T value
    ) {
        SynchedFrame frame = SYNCHED_FRAME.get();
        if (frame != null && accessor != null && frame.definedIds().add(accessor.id())) {
            frame.builder().define(accessor, value);
        }
    }

    /** No-op target for rewritten legacy {@code super.defineSynchedData()} calls on Entity hierarchies. */
    public static void noopDefineSynchedData(Entity ignored) {
    }

    /** No-op target for rewritten legacy {@code super.addAdditionalSaveData(CompoundTag)} / {@code readAdditionalSaveData(CompoundTag)}. */
    public static void noopSaveData(Entity ignored, net.minecraft.nbt.CompoundTag tag) {
    }

    /** Bridges legacy {@code Entity.hurt(DamageSource, float)} / {@code LivingEntity.hurt(...)} -> {@code hurtOrSimulate}. */
    public static boolean hurtEntity(
            Entity entity,
            net.minecraft.world.damagesource.DamageSource source,
            float amount
    ) {
        return entity != null && source != null && entity.hurtOrSimulate(source, amount);
    }

    /** Bridges legacy {@code Entity.gameEvent(GameEvent)} onto {@code Entity.gameEvent(Holder<GameEvent>)}. */
    public static void entityGameEvent(Entity entity, net.minecraft.world.level.gameevent.GameEvent event) {
        if (entity != null) {
            entity.gameEvent(LegacyWorldgenAndDataBridge.gameEventHolder(event));
        }
    }

    /** Bridges legacy {@code Entity.gameEvent(GameEvent, Entity)} onto {@code Entity.gameEvent(Holder<GameEvent>, Entity)}. */
    public static void entityGameEvent(
            Entity entity,
            net.minecraft.world.level.gameevent.GameEvent event,
            Entity source
    ) {
        if (entity != null) {
            entity.gameEvent(LegacyWorldgenAndDataBridge.gameEventHolder(event), source);
        }
    }

    /** Bridges removed 1-arg {@code EntityType.create(Level)} -> {@code create(Level, EntitySpawnReason.EVENT)}. */
    public static Entity createEntity(net.minecraft.world.entity.EntityType<?> type, Level level) {
        return type != null && level != null
                ? type.create(level, net.minecraft.world.entity.EntitySpawnReason.EVENT)
                : null;
    }

    /** Bridges 2-arg {@code WalkAnimationState.update(speed, lerp)} -> 3-arg with {@code 1.0F} scale. */
    public static void updateWalkAnimation(net.minecraft.world.entity.WalkAnimationState state, float speed, float lerp) {
        if (state != null) {
            state.update(speed, lerp, 1.0F);
        }
    }

    /** Bridges removed static {@code LivingEntity.getSlotForHand(InteractionHand)}. */
    public static net.minecraft.world.entity.EquipmentSlot getSlotForHand(
            net.minecraft.world.InteractionHand hand
    ) {
        return hand == net.minecraft.world.InteractionHand.OFF_HAND
                ? net.minecraft.world.entity.EquipmentSlot.OFFHAND
                : net.minecraft.world.entity.EquipmentSlot.MAINHAND;
    }

    /** Bridges removed {@code Player.displayClientMessage(Component, boolean)}. */
    public static void displayClientMessage(
            net.minecraft.world.entity.player.Player player,
            net.minecraft.network.chat.Component message,
            boolean actionBar
    ) {
        if (player == null || message == null) {
            return;
        }
        if (actionBar) {
            player.sendOverlayMessage(message);
        } else {
            player.sendSystemMessage(message);
        }
    }

    /** Superclass adapter supplying MC 26.3 concrete Entity methods for legacy direct Entity subclasses. */
    public static abstract class LegacyEntity extends net.minecraft.world.entity.Entity {
        public LegacyEntity(net.minecraft.world.entity.EntityType<?> type, Level level) {
            super(type, level);
        }

        protected void defineSynchedData() {
        }

        @Override
        protected void defineSynchedData(net.minecraft.network.syncher.SynchedEntityData.Builder builder) {
            invokeLegacyDefineSynchedData(this, builder);
        }

        @Override
        public boolean hurtServer(
                net.minecraft.server.level.ServerLevel level,
                net.minecraft.world.damagesource.DamageSource source,
                float amount
        ) {
            return false;
        }

        @Override
        protected void readAdditionalSaveData(net.minecraft.world.level.storage.ValueInput input) {
        }

        @Override
        protected void addAdditionalSaveData(net.minecraft.world.level.storage.ValueOutput output) {
        }

        protected void readAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        }

        protected void addAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        }

        public void onAddedToLevel() {
        }

        public boolean isInvulnerableTo(net.minecraft.world.damagesource.DamageSource source) {
            return isInvulnerableToEntity(this, source);
        }

        protected void checkInsideBlocks() {
        }

        protected net.minecraft.nbt.ListTag newDoubleList(double... values) {
            return createDoubleList(this, values);
        }
    }

    /** Superclass adapter supplying {@code defineSynchedData(Builder)} for legacy direct Projectile subclasses. */
    public static abstract class LegacyProjectile extends net.minecraft.world.entity.projectile.Projectile {
        protected LegacyProjectile(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.projectile.Projectile> type,
                Level level
        ) {
            super(type, level);
        }

        protected void defineSynchedData() {
        }

        @Override
        protected void defineSynchedData(net.minecraft.network.syncher.SynchedEntityData.Builder builder) {
            invokeLegacyDefineSynchedData(this, builder);
        }

        protected void readAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        }

        protected void addAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        }

        public void onAddedToLevel() {
        }

        public boolean isInvulnerableTo(net.minecraft.world.damagesource.DamageSource source) {
            return isInvulnerableToEntity(this, source);
        }

        protected void checkInsideBlocks() {
        }

        protected net.minecraft.nbt.ListTag newDoubleList(double... values) {
            return createDoubleList(this, values);
        }
    }

    /** Superclass adapter supplying {@code defineSynchedData(Builder)} and legacy shooter constructor for ThrowableProjectile. */
    public static abstract class LegacyThrowableProjectile
            extends net.minecraft.world.entity.projectile.ThrowableProjectile {
        protected LegacyThrowableProjectile(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.projectile.ThrowableProjectile> type,
                Level level
        ) {
            super(type, level);
        }

        protected LegacyThrowableProjectile(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.projectile.ThrowableProjectile> type,
                double x,
                double y,
                double z,
                Level level
        ) {
            super(type, x, y, z, level);
        }

        protected LegacyThrowableProjectile(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.projectile.ThrowableProjectile> type,
                LivingEntity shooter,
                Level level
        ) {
            super(
                    type,
                    shooter != null ? shooter.getX() : 0.0D,
                    shooter != null ? shooter.getEyeY() - 0.10000000149011612D : 0.0D,
                    shooter != null ? shooter.getZ() : 0.0D,
                    level
            );
            if (shooter != null) {
                setOwner(shooter);
            }
        }

        protected void defineSynchedData() {
        }

        @Override
        protected void defineSynchedData(net.minecraft.network.syncher.SynchedEntityData.Builder builder) {
            invokeLegacyDefineSynchedData(this, builder);
        }

        protected void readAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        }

        protected void addAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        }

        public void onAddedToLevel() {
        }

        public boolean isInvulnerableTo(net.minecraft.world.damagesource.DamageSource source) {
            return isInvulnerableToEntity(this, source);
        }

        protected void checkInsideBlocks() {
        }

        protected net.minecraft.nbt.ListTag newDoubleList(double... values) {
            return createDoubleList(this, values);
        }
    }

    public static void noopEntityMethod(Entity ignored) {
    }

    public static void updateSwingTime(LivingEntity ignored) {
    }

    public static net.minecraft.world.entity.item.ItemEntity spawnAtLocation(
            Entity entity,
            net.minecraft.world.item.ItemStack stack,
            float yOffset
    ) {
        if (entity == null || stack == null || stack.isEmpty()) {
            return null;
        }
        if (entity.level() instanceof net.minecraft.server.level.ServerLevel sl) {
            return entity.spawnAtLocation(sl, stack, yOffset);
        }
        return null;
    }

    public static net.minecraft.world.entity.item.ItemEntity spawnAtLocation(
            Entity entity,
            net.minecraft.world.item.ItemStack stack
    ) {
        return spawnAtLocation(entity, stack, 0.0F);
    }

    public static net.minecraft.world.entity.item.ItemEntity spawnAtLocation(
            Entity entity,
            net.minecraft.world.level.ItemLike item
    ) {
        if (entity == null || item == null) {
            return null;
        }
        if (entity.level() instanceof net.minecraft.server.level.ServerLevel sl) {
            return entity.spawnAtLocation(sl, item);
        }
        return null;
    }

    public static net.minecraft.world.entity.item.ItemEntity spawnAtLocation(
            Entity entity,
            net.minecraft.world.level.ItemLike item,
            int yOffset
    ) {
        if (entity == null || item == null) {
            return null;
        }
        if (entity.level() instanceof net.minecraft.server.level.ServerLevel sl) {
            return entity.spawnAtLocation(
                    sl,
                    LegacyWorldgenAndDataBridge.safeGetDefaultInstance(item.asItem()),
                    (float) yOffset
            );
        }
        return null;
    }

    public static void setMaxUpStep(Entity entity, float stepHeight) {
        if (entity instanceof LivingEntity le) {
            try {
                var inst = le.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.STEP_HEIGHT);
                if (inst != null) {
                    inst.setBaseValue(stepHeight);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    public static java.util.UUID getOwnerUUID(net.minecraft.world.entity.TamableAnimal animal) {
        if (animal == null) {
            return null;
        }
        var ref = animal.getOwnerReference();
        return ref != null ? ref.getUUID() : null;
    }

    public static void setOwnerUUID(net.minecraft.world.entity.TamableAnimal animal, java.util.UUID uuid) {
        if (animal != null) {
            animal.setOwnerReference(uuid != null ? net.minecraft.world.entity.EntityReference.of(uuid) : null);
        }
    }

    public static void setTame(net.minecraft.world.entity.TamableAnimal animal, boolean tame) {
        if (animal != null) {
            animal.setTame(tame, true);
        }
    }

    public static net.minecraft.world.entity.ai.attributes.AttributeInstance getAttribute(
            LivingEntity entity,
            net.minecraft.world.entity.ai.attributes.Attribute attribute
    ) {
        if (entity == null || attribute == null) {
            return null;
        }
        try {
            var holder = net.minecraft.core.registries.BuiltInRegistries.ATTRIBUTE.wrapAsHolder(attribute);
            return entity.getAttribute(holder);
        } catch (Throwable t) {
            return null;
        }
    }

    public static double getAttributeValue(
            LivingEntity entity,
            net.minecraft.world.entity.ai.attributes.Attribute attribute
    ) {
        var inst = getAttribute(entity, attribute);
        return inst != null ? inst.getValue() : (attribute != null ? attribute.getDefaultValue() : 0.0D);
    }

    public static double getAttributeBaseValue(
            LivingEntity entity,
            net.minecraft.world.entity.ai.attributes.Attribute attribute
    ) {
        var inst = getAttribute(entity, attribute);
        return inst != null ? inst.getBaseValue() : (attribute != null ? attribute.getDefaultValue() : 0.0D);
    }

    public static boolean isInvulnerableToEntity(
            Entity entity,
            net.minecraft.world.damagesource.DamageSource source
    ) {
        return entity != null && entity.isInvulnerable();
    }

    public static boolean startRidingEntity(Entity rider, Entity vehicle, boolean force) {
        return rider != null && vehicle != null && rider.startRiding(vehicle, force, true);
    }

    public static net.minecraft.nbt.ListTag createDoubleList(Entity ignored, double... values) {
        net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
        if (values != null) {
            for (double v : values) {
                list.add(net.minecraft.nbt.DoubleTag.valueOf(v));
            }
        }
        return list;
    }

    public static net.minecraft.server.MinecraftServer getEntityServer(Entity entity) {
        return entity != null && entity.level() != null ? entity.level().getServer() : null;
    }

    public static void killEntity(Entity entity) {
        if (entity == null) {
            return;
        }
        if (entity.level() instanceof net.minecraft.server.level.ServerLevel sl) {
            entity.kill(sl);
        } else {
            entity.discard();
        }
    }

    public static boolean isControlledByLocalInstance(Entity entity) {
        return entity != null && entity.isLocalInstanceAuthoritative();
    }

    public static java.util.Collection<net.minecraft.world.entity.item.ItemEntity> captureDrops(Entity entity) {
        return null;
    }

    public static java.util.Collection<net.minecraft.world.entity.item.ItemEntity> captureDrops(
            Entity entity,
            java.util.Collection<net.minecraft.world.entity.item.ItemEntity> drops
    ) {
        return null;
    }

    public static double getFluidTypeHeight(
            Entity entity,
            io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.FluidType type
    ) {
        return entity != null && entity.isInWater() ? 0.5D : 0.0D;
    }

    public static boolean isInFluidType(Entity entity, net.minecraft.world.level.material.FluidState state) {
        return entity != null && state != null && !state.isEmpty() && entity.isInWater();
    }

    public static boolean isInFluidType(
            Entity entity,
            java.util.function.BiPredicate<io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.FluidType, Double> predicate
    ) {
        return entity != null && entity.isInWater();
    }

    public static boolean canFluidExtinguish(
            Entity entity,
            io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.FluidType type
    ) {
        return true;
    }

    public static boolean isPushedByFluid(
            Entity entity,
            io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.FluidType type
    ) {
        return entity == null || entity.isPushedByFluid();
    }

    public static boolean moveInFluid(
            Entity entity,
            net.minecraft.world.level.material.FluidState state,
            net.minecraft.world.phys.Vec3 movement,
            double gravity
    ) {
        return false;
    }

    public static void doEnchantDamageEffects(Entity self, LivingEntity attacker, Entity target) {
    }

    public static boolean causeFallDamage(
            Entity entity,
            float distance,
            float multiplier,
            net.minecraft.world.damagesource.DamageSource source
    ) {
        return entity != null && entity.causeFallDamage((double) distance, multiplier, source);
    }

    public static int calculateFallDamage(LivingEntity entity, float distance, float multiplier) {
        if (entity == null) {
            return 0;
        }
        return Math.max(0, net.minecraft.util.Mth.ceil((distance - 3.0F) * multiplier));
    }

    public static boolean saveEntity(Entity entity, net.minecraft.nbt.CompoundTag tag) {
        return false;
    }

    public static net.minecraft.nbt.CompoundTag saveWithoutId(Entity entity, net.minecraft.nbt.CompoundTag tag) {
        return tag != null ? tag : new net.minecraft.nbt.CompoundTag();
    }

    public static net.minecraft.nbt.CompoundTag serializeEntityNbt(
            Entity entity,
            net.minecraft.core.HolderLookup.Provider provider
    ) {
        return new net.minecraft.nbt.CompoundTag();
    }

    public static void deserializeEntityNbt(
            Entity entity,
            net.minecraft.core.HolderLookup.Provider provider,
            net.minecraft.nbt.CompoundTag tag
    ) {
    }

    public static double getPassengersRidingOffset(Entity entity) {
        return entity != null ? entity.getBbHeight() * 0.75D : 0.0D;
    }

    public static void sendPairingData(
            Entity entity,
            net.minecraft.server.level.ServerPlayer player,
            java.util.function.Consumer<net.minecraft.network.protocol.common.custom.CustomPacketPayload> bundleBuilder
    ) {
    }

    public static void swingEntity(LivingEntity entity, net.minecraft.world.InteractionHand hand) {
        if (entity != null && hand != null) {
            entity.swing(hand, net.minecraft.world.item.component.SwingAnimation.DEFAULT, false);
        }
    }

    public static void swingEntity(LivingEntity entity, net.minecraft.world.InteractionHand hand, boolean updateSelf) {
        if (entity != null && hand != null) {
            entity.swing(hand, net.minecraft.world.item.component.SwingAnimation.DEFAULT, updateSelf);
        }
    }

    public static boolean hasEffect(LivingEntity entity, net.minecraft.world.effect.MobEffect effect) {
        if (entity == null || effect == null) {
            return false;
        }
        try {
            return entity.hasEffect(net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.wrapAsHolder(effect));
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean removeEffect(LivingEntity entity, net.minecraft.world.effect.MobEffect effect) {
        if (entity == null || effect == null) {
            return false;
        }
        try {
            return entity.removeEffect(net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.wrapAsHolder(effect));
        } catch (Throwable t) {
            return false;
        }
    }

    public static net.minecraft.world.effect.MobEffectInstance getEffect(
            LivingEntity entity,
            net.minecraft.world.effect.MobEffect effect
    ) {
        if (entity == null || effect == null) {
            return null;
        }
        try {
            return entity.getEffect(net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.wrapAsHolder(effect));
        } catch (Throwable t) {
            return null;
        }
    }

    public static boolean doHurtTarget(LivingEntity attacker, Entity target) {
        if (attacker == null || target == null) {
            return false;
        }
        if (attacker.level() instanceof net.minecraft.server.level.ServerLevel sl) {
            return attacker.doHurtTarget(sl, target);
        }
        return false;
    }

    public static boolean randomTeleport(LivingEntity entity, double x, double y, double z, boolean broadcast) {
        if (entity == null) {
            return false;
        }
        return entity.randomTeleport(x, y, z, broadcast, state -> true);
    }

    public static void broadcastBreakEvent(LivingEntity entity, net.minecraft.world.entity.EquipmentSlot slot) {
    }

    public static void broadcastBreakEvent(LivingEntity entity, net.minecraft.world.InteractionHand hand) {
    }

    public static boolean killedEntity(
            LivingEntity self,
            net.minecraft.server.level.ServerLevel level,
            LivingEntity victim
    ) {
        return true;
    }

    public static void dropCustomDeathLoot(
            LivingEntity self,
            net.minecraft.world.damagesource.DamageSource source,
            int looting,
            boolean recentlyHit
    ) {
    }

    public static void dropAllDeathLoot(LivingEntity self, net.minecraft.world.damagesource.DamageSource source) {
    }

    public static void dropFromLootTable(
            LivingEntity self,
            net.minecraft.world.damagesource.DamageSource source,
            boolean recentlyHit
    ) {
    }

    public static int getExperienceReward(LivingEntity self) {
        return 5;
    }

    public static boolean onSoulSpeedBlock(LivingEntity self) {
        return false;
    }

    public static void removeSoulSpeed(LivingEntity self) {
    }

    public static boolean shouldRemoveSoulSpeed(
            LivingEntity self,
            net.minecraft.world.level.block.state.BlockState state
    ) {
        return false;
    }

    public static void tryAddSoulSpeed(LivingEntity self) {
    }

    public static float getRestrictRadius(net.minecraft.world.entity.Mob mob) {
        return mob != null ? (float) mob.getHomeRadius() : -1.0F;
    }

    public static void dropLeash(net.minecraft.world.entity.Mob mob, boolean broadcast, boolean dropItem) {
        if (mob != null) {
            if (dropItem) {
                mob.dropLeash();
            } else {
                mob.removeLeash();
            }
        }
    }

    public static void noopLeashDistance(Entity ignored, float distance) {
    }

    public static void customServerAiStep(net.minecraft.world.entity.Mob mob) {
    }

    public static net.minecraft.world.entity.SpawnGroupData finalizeSpawn(
            net.minecraft.world.entity.Mob mob,
            net.minecraft.world.level.ServerLevelAccessor level,
            net.minecraft.world.DifficultyInstance difficulty,
            net.minecraft.world.entity.EntitySpawnReason reason,
            net.minecraft.world.entity.SpawnGroupData groupData,
            net.minecraft.nbt.CompoundTag tag
    ) {
        return mob != null ? mob.finalizeSpawn(level, difficulty, reason, groupData) : groupData;
    }

    public static boolean shouldDespawnInPeaceful(net.minecraft.world.entity.Mob mob) {
        return mob instanceof net.minecraft.world.entity.monster.Enemy;
    }

    public static net.minecraft.world.entity.Mob convertMobTo(
            net.minecraft.world.entity.Mob mob,
            net.minecraft.world.entity.EntityType<?> type,
            boolean keepEquipment
    ) {
        return null;
    }

    public static void populateDefaultEquipmentEnchantments(
            net.minecraft.world.entity.Mob mob,
            net.minecraft.util.RandomSource random,
            net.minecraft.world.DifficultyInstance difficulty
    ) {
    }

    public static boolean isBrightEnoughToSpawn(
            net.minecraft.client.renderer.block.BlockAndTintGetter level,
            net.minecraft.core.BlockPos pos
    ) {
        return level != null && pos != null && level.getRawBrightness(pos, 0) > 8;
    }

    public static void causeExtraKnockback(
            LivingEntity attacker,
            Entity target,
            float strength,
            net.minecraft.world.phys.Vec3 direction
    ) {
    }

    public static int getArrowKnockback(net.minecraft.world.entity.projectile.arrow.AbstractArrow arrow) {
        return 0;
    }

    public static boolean isArrowShotFromCrossbow(net.minecraft.world.entity.projectile.arrow.AbstractArrow arrow) {
        return false;
    }

    public static double getArrowBaseDamage(net.minecraft.world.entity.projectile.arrow.AbstractArrow arrow) {
        return 2.0D;
    }

    /** Superclass adapter adding legacy 3-arg {@code ServerBossEvent(name, color, overlay)} constructor. */
    public static class LegacyServerBossEvent extends net.minecraft.server.level.ServerBossEvent {
        public LegacyServerBossEvent(
                net.minecraft.network.chat.Component name,
                net.minecraft.world.BossEvent.BossBarColor color,
                net.minecraft.world.BossEvent.BossBarOverlay overlay
        ) {
            super(
                    java.util.UUID.randomUUID(),
                    name != null ? name : net.minecraft.network.chat.Component.empty(),
                    color != null ? color : net.minecraft.world.BossEvent.BossBarColor.PURPLE,
                    overlay != null ? overlay : net.minecraft.world.BossEvent.BossBarOverlay.PROGRESS
            );
        }

        public LegacyServerBossEvent(
                java.util.UUID id,
                net.minecraft.network.chat.Component name,
                net.minecraft.world.BossEvent.BossBarColor color,
                net.minecraft.world.BossEvent.BossBarOverlay overlay
        ) {
            super(
                    id != null ? id : java.util.UUID.randomUUID(),
                    name != null ? name : net.minecraft.network.chat.Component.empty(),
                    color != null ? color : net.minecraft.world.BossEvent.BossBarColor.PURPLE,
                    overlay != null ? overlay : net.minecraft.world.BossEvent.BossBarOverlay.PROGRESS
            );
        }
    }

    public static net.minecraft.server.level.ServerBossEvent createServerBossEvent(
            net.minecraft.network.chat.Component name,
            net.minecraft.world.BossEvent.BossBarColor color,
            net.minecraft.world.BossEvent.BossBarOverlay overlay
    ) {
        return new LegacyServerBossEvent(name, color, overlay);
    }

    /** Superclass adapter restoring legacy {@code ThrowableItemProjectile} constructors and synched/NBT hooks. */
    public static abstract class LegacyThrowableItemProjectile
            extends net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile {
        public LegacyThrowableItemProjectile(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile> type,
                Level level
        ) {
            super(type, level);
        }

        public LegacyThrowableItemProjectile(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile> type,
                double x,
                double y,
                double z,
                Level level
        ) {
            super(type, x, y, z, level, ItemStack.EMPTY);
        }

        public LegacyThrowableItemProjectile(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile> type,
                double x,
                double y,
                double z,
                Level level,
                ItemStack item
        ) {
            super(type, x, y, z, level, item != null ? item : ItemStack.EMPTY);
        }

        public LegacyThrowableItemProjectile(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile> type,
                LivingEntity shooter,
                Level level
        ) {
            super(type, shooter, level, ItemStack.EMPTY);
        }

        public LegacyThrowableItemProjectile(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile> type,
                LivingEntity shooter,
                Level level,
                ItemStack item
        ) {
            super(type, shooter, level, item != null ? item : ItemStack.EMPTY);
        }

        protected void defineSynchedData() {
        }

        @Override
        protected void defineSynchedData(net.minecraft.network.syncher.SynchedEntityData.Builder builder) {
            super.defineSynchedData(builder);
            invokeLegacyDefineSynchedData(this, builder);
        }

        protected void readAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        }

        protected void addAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        }

        public void onAddedToLevel() {
        }

        public boolean isInvulnerableTo(net.minecraft.world.damagesource.DamageSource source) {
            return isInvulnerableToEntity(this, source);
        }

        protected void checkInsideBlocks() {
        }
    }

    /** Superclass adapter restoring legacy {@code AbstractArrow} constructors and default pickup item fallback. */
    public static abstract class LegacyAbstractArrow
            extends net.minecraft.world.entity.projectile.arrow.AbstractArrow {
        protected LegacyAbstractArrow(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.projectile.arrow.AbstractArrow> type,
                Level level
        ) {
            super(type, level);
        }

        protected LegacyAbstractArrow(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.projectile.arrow.AbstractArrow> type,
                double x,
                double y,
                double z,
                Level level
        ) {
            super(type, x, y, z, level, new ItemStack(net.minecraft.world.item.Items.ARROW), null);
        }

        protected LegacyAbstractArrow(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.projectile.arrow.AbstractArrow> type,
                double x,
                double y,
                double z,
                Level level,
                ItemStack pickupItemStack
        ) {
            super(
                    type, x, y, z, level,
                    pickupItemStack != null ? pickupItemStack : new ItemStack(net.minecraft.world.item.Items.ARROW),
                    null
            );
        }

        protected LegacyAbstractArrow(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.projectile.arrow.AbstractArrow> type,
                double x,
                double y,
                double z,
                Level level,
                ItemStack pickupItemStack,
                ItemStack firedFromWeapon
        ) {
            super(
                    type, x, y, z, level,
                    pickupItemStack != null ? pickupItemStack : new ItemStack(net.minecraft.world.item.Items.ARROW),
                    firedFromWeapon
            );
        }

        protected LegacyAbstractArrow(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.projectile.arrow.AbstractArrow> type,
                LivingEntity owner,
                Level level
        ) {
            super(type, owner, level, new ItemStack(net.minecraft.world.item.Items.ARROW), null);
        }

        protected LegacyAbstractArrow(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.projectile.arrow.AbstractArrow> type,
                LivingEntity owner,
                Level level,
                ItemStack pickupItemStack
        ) {
            super(
                    type, owner, level,
                    pickupItemStack != null ? pickupItemStack : new ItemStack(net.minecraft.world.item.Items.ARROW),
                    null
            );
        }

        protected LegacyAbstractArrow(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.projectile.arrow.AbstractArrow> type,
                LivingEntity owner,
                Level level,
                ItemStack pickupItemStack,
                ItemStack firedFromWeapon
        ) {
            super(
                    type, owner, level,
                    pickupItemStack != null ? pickupItemStack : new ItemStack(net.minecraft.world.item.Items.ARROW),
                    firedFromWeapon
            );
        }

        @Override
        protected ItemStack getDefaultPickupItem() {
            return new ItemStack(net.minecraft.world.item.Items.ARROW);
        }

        protected void defineSynchedData() {
        }

        @Override
        protected void defineSynchedData(net.minecraft.network.syncher.SynchedEntityData.Builder builder) {
            super.defineSynchedData(builder);
            invokeLegacyDefineSynchedData(this, builder);
        }

        protected void readAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        }

        protected void addAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        }

        public void onAddedToLevel() {
        }

        public boolean isInvulnerableTo(net.minecraft.world.damagesource.DamageSource source) {
            return isInvulnerableToEntity(this, source);
        }

        protected void checkInsideBlocks() {
        }
    }

    /** Superclass adapter restoring legacy {@code Fireball} (dx, dy, dz) constructors. */
    public static abstract class LegacyFireball
            extends net.minecraft.world.entity.projectile.hurtingprojectile.Fireball {
        public LegacyFireball(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.projectile.hurtingprojectile.Fireball> type,
                Level level
        ) {
            super(type, level);
        }

        public LegacyFireball(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.projectile.hurtingprojectile.Fireball> type,
                double x,
                double y,
                double z,
                double dx,
                double dy,
                double dz,
                Level level
        ) {
            super(type, x, y, z, new net.minecraft.world.phys.Vec3(dx, dy, dz), level);
        }

        public LegacyFireball(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.projectile.hurtingprojectile.Fireball> type,
                double x,
                double y,
                double z,
                net.minecraft.world.phys.Vec3 movement,
                Level level
        ) {
            super(type, x, y, z, movement != null ? movement : net.minecraft.world.phys.Vec3.ZERO, level);
        }

        public LegacyFireball(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.projectile.hurtingprojectile.Fireball> type,
                LivingEntity owner,
                double dx,
                double dy,
                double dz,
                Level level
        ) {
            super(type, owner, new net.minecraft.world.phys.Vec3(dx, dy, dz), level);
        }

        public LegacyFireball(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.projectile.hurtingprojectile.Fireball> type,
                LivingEntity owner,
                net.minecraft.world.phys.Vec3 movement,
                Level level
        ) {
            super(type, owner, movement != null ? movement : net.minecraft.world.phys.Vec3.ZERO, level);
        }

        protected void defineSynchedData() {
        }

        @Override
        protected void defineSynchedData(net.minecraft.network.syncher.SynchedEntityData.Builder builder) {
            super.defineSynchedData(builder);
            invokeLegacyDefineSynchedData(this, builder);
        }

        protected void readAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        }

        protected void addAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        }
    }

    /** Superclass adapter restoring legacy 2-arg {@code Boat(EntityType, Level)} constructor and chest helpers. */
    public static class LegacyBoat extends net.minecraft.world.entity.vehicle.boat.Boat {
        public LegacyBoat(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.vehicle.boat.Boat> type,
                Level level
        ) {
            super(type, level, () -> net.minecraft.world.item.Items.OAK_BOAT);
        }

        public LegacyBoat(
                net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.vehicle.boat.Boat> type,
                Level level,
                java.util.function.Supplier<net.minecraft.world.item.Item> dropItem
        ) {
            super(type, level, dropItem != null ? dropItem : () -> net.minecraft.world.item.Items.OAK_BOAT);
        }

        protected void defineSynchedData() {
        }

        @Override
        protected void defineSynchedData(net.minecraft.network.syncher.SynchedEntityData.Builder builder) {
            super.defineSynchedData(builder);
            invokeLegacyDefineSynchedData(this, builder);
        }

        protected void readAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        }

        protected void addAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        }

        public void addChestVehicleSaveData(net.minecraft.nbt.CompoundTag tag) {
        }

        public void readChestVehicleSaveData(net.minecraft.nbt.CompoundTag tag) {
        }

        public void chestVehicleDestroyed(
                net.minecraft.world.damagesource.DamageSource source,
                Level level,
                Entity vehicle
        ) {
        }

        protected void destroy(net.minecraft.world.item.Item dropItem) {
        }
    }

    public static net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownSplashPotion createThrownSplashPotion(
            Level level,
            LivingEntity shooter
    ) {
        return new net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownSplashPotion(
                level, shooter, new ItemStack(net.minecraft.world.item.Items.SPLASH_POTION)
        );
    }

    public static net.minecraft.world.phys.Vec3 createVec3FromVector3f(org.joml.Vector3f v) {
        return v != null ? new net.minecraft.world.phys.Vec3(v.x(), v.y(), v.z()) : net.minecraft.world.phys.Vec3.ZERO;
    }

    public static net.minecraft.world.phys.AABB createAabbFromBlockPos(
            net.minecraft.core.BlockPos a,
            net.minecraft.core.BlockPos b
    ) {
        if (a == null && b == null) {
            return new net.minecraft.world.phys.AABB(0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D);
        }
        net.minecraft.core.BlockPos first = a != null ? a : b;
        net.minecraft.core.BlockPos second = b != null ? b : a;
        return new net.minecraft.world.phys.AABB(
                first.getX(), first.getY(), first.getZ(),
                second.getX(), second.getY(), second.getZ()
        );
    }

    public static net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket createClientboundTeleportEntityPacket(
            Entity entity
    ) {
        if (entity == null) {
            return new net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket(
                    0,
                    new net.minecraft.world.entity.PositionMoveRotation(
                            net.minecraft.world.phys.Vec3.ZERO,
                            net.minecraft.world.phys.Vec3.ZERO,
                            0.0F,
                            0.0F
                    ),
                    java.util.Set.of(),
                    false
            );
        }
        return new net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket(
                entity.getId(),
                net.minecraft.world.entity.PositionMoveRotation.of(entity),
                java.util.Set.of(),
                entity.onGround()
        );
    }

    public static net.minecraft.world.entity.item.ItemEntity dropPlayerItem(
            net.minecraft.world.entity.player.Player player,
            ItemStack stack,
            boolean dropAround
    ) {
        return player != null && stack != null
                ? player.drop(stack, dropAround, net.minecraft.util.Prediction.SERVER_ONLY)
                : null;
    }

    public static net.minecraft.world.entity.item.ItemEntity dropPlayerItem(
            net.minecraft.world.entity.player.Player player,
            ItemStack stack,
            boolean dropAround,
            boolean includeThrowerName
    ) {
        return dropPlayerItem(player, stack, dropAround);
    }

    public static float getFallDistance(Entity entity) {
        return entity != null ? (float) entity.fallDistance : 0.0F;
    }

    public static void setFallDistance(Entity entity, float dist) {
        if (entity != null) {
            entity.fallDistance = dist;
        }
    }

    public static float getBlockStateFriction(
            net.minecraft.world.level.block.state.BlockState state,
            net.minecraft.world.level.LevelReader level,
            net.minecraft.core.BlockPos pos,
            Entity entity
    ) {
        return state != null ? state.getBlock().getFriction() : 0.6F;
    }

    public static void eyeOfEnderSignalTo(
            net.minecraft.world.entity.projectile.EyeOfEnder eye,
            net.minecraft.core.BlockPos pos
    ) {
        if (eye != null && pos != null) {
            eye.signalTo(net.minecraft.world.phys.Vec3.atCenterOf(pos));
        }
    }

    private static final class InventorySlotList extends java.util.AbstractList<ItemStack> {
        private final net.minecraft.world.entity.player.Inventory inv;
        private final int baseSlot;
        private final int slotCount;

        InventorySlotList(net.minecraft.world.entity.player.Inventory inv, int baseSlot, int slotCount) {
            this.inv = inv;
            this.baseSlot = baseSlot;
            this.slotCount = slotCount;
        }

        @Override
        public ItemStack get(int index) {
            java.util.Objects.checkIndex(index, slotCount);
            ItemStack s = inv.getItem(baseSlot + index);
            return s != null ? s : ItemStack.EMPTY;
        }

        @Override
        public ItemStack set(int index, ItemStack element) {
            java.util.Objects.checkIndex(index, slotCount);
            ItemStack prev = get(index);
            inv.setItem(baseSlot + index, element != null ? element : ItemStack.EMPTY);
            return prev;
        }

        @Override
        public int size() {
            return slotCount;
        }
    }

    private static final class InventorySlotNonNullList extends net.minecraft.core.NonNullList<ItemStack> {
        InventorySlotNonNullList(net.minecraft.world.entity.player.Inventory inv, int baseSlot, int slotCount) {
            super(new InventorySlotList(inv, baseSlot, slotCount), ItemStack.EMPTY);
        }
    }

    public static net.minecraft.core.NonNullList<ItemStack> getInventoryArmor(
            net.minecraft.world.entity.player.Inventory inv
    ) {
        return inv != null
                ? new InventorySlotNonNullList(inv, 36, 4)
                : net.minecraft.core.NonNullList.withSize(4, ItemStack.EMPTY);
    }

    public static net.minecraft.core.NonNullList<ItemStack> getInventoryOffhand(
            net.minecraft.world.entity.player.Inventory inv
    ) {
        return inv != null
                ? new InventorySlotNonNullList(inv, net.minecraft.world.entity.player.Inventory.SLOT_OFFHAND, 1)
                : net.minecraft.core.NonNullList.withSize(1, ItemStack.EMPTY);
    }

    private static final io.github.mcbridge.shim.WeakIdentityMap<Entity, net.minecraft.nbt.CompoundTag> PERSISTENT_DATA =
            new io.github.mcbridge.shim.WeakIdentityMap<>();
    private static final io.github.mcbridge.shim.WeakIdentityMap<Entity, net.minecraft.core.BlockPos> PORTAL_ENTRANCE_POS =
            new io.github.mcbridge.shim.WeakIdentityMap<>();

    public static net.minecraft.nbt.CompoundTag getPersistentData(Entity entity) {
        if (entity == null) {
            return new net.minecraft.nbt.CompoundTag();
        }
        return PERSISTENT_DATA.computeIfAbsent(entity, ignored -> new net.minecraft.nbt.CompoundTag());
    }

    public static net.minecraft.core.BlockPos getPortalEntrancePos(Entity entity) {
        return entity != null ? PORTAL_ENTRANCE_POS.get(entity) : null;
    }

    public static void setPortalEntrancePos(Entity entity, net.minecraft.core.BlockPos pos) {
        if (entity != null) {
            if (pos == null) {
                PORTAL_ENTRANCE_POS.remove(entity);
            } else {
                PORTAL_ENTRANCE_POS.put(entity, pos);
            }
        }
    }

    private static final io.github.mcbridge.shim.WeakIdentityMap<Entity, Boolean> ENTITY_NO_CULLING =
            new io.github.mcbridge.shim.WeakIdentityMap<>();
    private static final io.github.mcbridge.shim.WeakIdentityMap<Entity, Double> ENTITY_LERP_X_ROT =
            new io.github.mcbridge.shim.WeakIdentityMap<>();
    private static final io.github.mcbridge.shim.WeakIdentityMap<Entity, Double> ENTITY_LERP_Y_ROT =
            new io.github.mcbridge.shim.WeakIdentityMap<>();

    public static boolean isEntitySwinging(Entity entity) {
        return entity instanceof LivingEntity le && le.isSwinging();
    }

    public static void setEntitySwinging(Entity entity, boolean swinging) {
        if (entity instanceof LivingEntity le && le.swingState != null) {
            if (swinging) {
                if (le.swingState.ticks <= 0) {
                    le.swingState.ticks = 1;
                }
            } else {
                le.swingState.ticks = 0;
            }
        }
    }

    public static int getSwingTime(Entity entity) {
        return entity instanceof LivingEntity le && le.swingState != null ? le.swingState.ticks : 0;
    }

    public static void setSwingTime(Entity entity, int ticks) {
        if (entity instanceof LivingEntity le && le.swingState != null) {
            le.swingState.ticks = ticks;
        }
    }

    public static net.minecraft.world.InteractionHand getSwingingArm(Entity entity) {
        if (entity instanceof LivingEntity le) {
            var cur = le.getCurrentSwing();
            if (cur != null && cur.hand() != null) {
                return cur.hand();
            }
        }
        return net.minecraft.world.InteractionHand.MAIN_HAND;
    }

    public static void setSwingingArm(Entity entity, net.minecraft.world.InteractionHand hand) {
    }

    public static float getAttackAnimField(Entity entity) {
        return entity instanceof LivingEntity le && le.swingState != null ? le.swingState.animation : 0.0F;
    }

    public static void setAttackAnimField(Entity entity, float anim) {
        if (entity instanceof LivingEntity le && le.swingState != null) {
            le.swingState.animation = anim;
        }
    }

    public static float getOAttackAnimField(Entity entity) {
        return entity instanceof LivingEntity le && le.swingState != null ? le.swingState.oldAnimation : 0.0F;
    }

    public static void setOAttackAnimField(Entity entity, float anim) {
        if (entity instanceof LivingEntity le && le.swingState != null) {
            le.swingState.oldAnimation = anim;
        }
    }

    public static boolean isEntityNoCulling(Entity entity) {
        return entity != null && Boolean.TRUE.equals(ENTITY_NO_CULLING.get(entity));
    }

    public static void setEntityNoCulling(Entity entity, boolean noCulling) {
        if (entity != null) {
            if (noCulling) {
                ENTITY_NO_CULLING.put(entity, Boolean.TRUE);
            } else {
                ENTITY_NO_CULLING.remove(entity);
            }
        }
    }

    public static double getLerpXRot(Entity entity) {
        if (entity == null) {
            return 0.0D;
        }
        Double stored = ENTITY_LERP_X_ROT.get(entity);
        if (stored != null) {
            return stored;
        }
        var interp = entity.getInterpolation();
        return interp != null ? interp.target().xRot() : entity.getXRot();
    }

    public static void setLerpXRot(Entity entity, double xRot) {
        if (entity != null) {
            ENTITY_LERP_X_ROT.put(entity, xRot);
        }
    }

    public static double getLerpYRot(Entity entity) {
        if (entity == null) {
            return 0.0D;
        }
        Double stored = ENTITY_LERP_Y_ROT.get(entity);
        if (stored != null) {
            return stored;
        }
        var interp = entity.getInterpolation();
        return interp != null ? interp.target().yRot() : entity.getYRot();
    }

    public static void setLerpYRot(Entity entity, double yRot) {
        if (entity != null) {
            ENTITY_LERP_Y_ROT.put(entity, yRot);
        }
    }

    public static boolean isArrowInGround(Entity entity) {
        return entity instanceof net.minecraft.world.entity.projectile.arrow.AbstractArrow arrow && arrow.isInGround();
    }

    public static void setArrowInGround(Entity entity, boolean inGround) {
        if (entity instanceof net.minecraft.world.entity.projectile.arrow.AbstractArrow arrow) {
            arrow.setInGround(inGround);
        }
    }

    public static void lerpEntityTo(Entity entity, double x, double y, double z, float yRot, float xRot, int steps) {
        if (entity != null) {
            entity.moveOrInterpolateTo(new net.minecraft.world.phys.Vec3(x, y, z), yRot, xRot);
        }
    }

    public static float lerpTargetXRot(Entity entity) {
        if (entity == null) {
            return 0.0F;
        }
        var interp = entity.getInterpolation();
        return interp != null ? interp.target().xRot() : entity.getXRot();
    }

    public static float lerpTargetYRot(Entity entity) {
        if (entity == null) {
            return 0.0F;
        }
        var interp = entity.getInterpolation();
        return interp != null ? interp.target().yRot() : entity.getYRot();
    }

    public static net.minecraft.world.InteractionResult interactEntity(
            Entity entity,
            net.minecraft.world.entity.player.Player player,
            net.minecraft.world.InteractionHand hand
    ) {
        return entity != null
                ? entity.interact(player, hand, net.minecraft.world.phys.Vec3.ZERO)
                : net.minecraft.world.InteractionResult.PASS;
    }

    public static net.minecraft.world.InteractionResult interactEntityAt(
            Entity entity,
            net.minecraft.world.entity.player.Player player,
            net.minecraft.world.phys.Vec3 vec,
            net.minecraft.world.InteractionHand hand
    ) {
        return entity != null
                ? entity.interact(player, hand, vec != null ? vec : net.minecraft.world.phys.Vec3.ZERO)
                : net.minecraft.world.InteractionResult.PASS;
    }

    public static net.minecraft.world.InteractionResult playerInteractOn(
            net.minecraft.world.entity.player.Player player,
            Entity entity,
            net.minecraft.world.InteractionHand hand
    ) {
        return player != null && entity != null
                ? player.interactOn(entity, hand, net.minecraft.world.phys.Vec3.ZERO)
                : net.minecraft.world.InteractionResult.PASS;
    }

    public static boolean isMultipartEntity(Entity entity) {
        return false;
    }

    public static io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.PartEntity<?>[] getEntityParts(Entity entity) {
        return null;
    }

    public static net.minecraft.nbt.CompoundTag getShoulderEntityLeft(net.minecraft.world.entity.player.Player player) {
        return new net.minecraft.nbt.CompoundTag();
    }

    public static boolean playerHasPermissions(net.minecraft.world.entity.player.Player player, int level) {
        if (player == null) {
            return false;
        }
        if (level <= 0 || player.isCreative()) {
            return true;
        }
        if (player.permissions() != null) {
            net.minecraft.server.permissions.Permission perm = switch (level) {
                case 1 -> net.minecraft.server.permissions.Permissions.COMMANDS_MODERATOR;
                case 2 -> net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER;
                case 3 -> net.minecraft.server.permissions.Permissions.COMMANDS_ADMIN;
                default -> net.minecraft.server.permissions.Permissions.COMMANDS_OWNER;
            };
            return player.permissions().hasPermission(perm);
        }
        return false;
    }

    public static Entity loadEntityRecursiveLegacy(
            net.minecraft.nbt.CompoundTag tag,
            Level level,
            java.util.function.Function<Entity, Entity> processor
    ) {
        if (tag == null || level == null) {
            return null;
        }
        return net.minecraft.world.entity.EntityType.loadEntityRecursive(
                tag,
                level,
                new net.minecraft.world.entity.EntitySpawnRequest(net.minecraft.world.entity.EntitySpawnReason.LOAD, false),
                e -> processor != null ? processor.apply(e) : e
        );
    }

    public static Entity loadEntityRecursiveWithReason(
            net.minecraft.nbt.CompoundTag tag,
            Level level,
            net.minecraft.world.entity.EntitySpawnReason reason,
            net.minecraft.world.entity.EntityProcessor processor
    ) {
        if (tag == null || level == null) {
            return null;
        }
        return net.minecraft.world.entity.EntityType.loadEntityRecursive(
                tag,
                level,
                new net.minecraft.world.entity.EntitySpawnRequest(
                        reason != null ? reason : net.minecraft.world.entity.EntitySpawnReason.LOAD,
                        false
                ),
                processor != null ? processor : e -> e
        );
    }

    public static <E extends LivingEntity> net.minecraft.world.entity.ai.Brain.Provider<E> brainProvider(
            java.util.Collection<? extends net.minecraft.world.entity.ai.memory.MemoryModuleType<?>> memories,
            java.util.Collection<? extends net.minecraft.world.entity.ai.sensing.SensorType<? extends net.minecraft.world.entity.ai.sensing.Sensor<? super E>>> sensors
    ) {
        return net.minecraft.world.entity.ai.Brain.provider(memories, sensors, e -> java.util.List.of());
    }

    public static void containerStartOpen(
            net.minecraft.world.Container container,
            net.minecraft.world.entity.player.Player player
    ) {
        if (container != null && player != null) {
            container.startOpen(player);
        }
    }

    public static void containerStopOpen(
            net.minecraft.world.Container container,
            net.minecraft.world.entity.player.Player player
    ) {
        if (container != null && player != null) {
            container.stopOpen(player);
        }
    }

    public static boolean isServerPvpAllowed(net.minecraft.server.MinecraftServer server) {
        if (server != null) {
            try {
                var overworld = server.overworld();
                if (overworld != null) {
                    Boolean allowed = overworld.getGameRules().get(net.minecraft.world.level.gamerules.GameRules.PVP);
                    return allowed == null || allowed;
                }
            } catch (Throwable ignored) {
            }
        }
        return true;
    }

    public static boolean biomeColdEnoughToSnow(net.minecraft.world.level.biome.Biome biome, net.minecraft.core.BlockPos pos) {
        return biome != null && pos != null && biome.coldEnoughToSnow(pos, 63);
    }

    public static net.minecraft.world.level.biome.Biome.Precipitation biomeGetPrecipitationAt(
            net.minecraft.world.level.biome.Biome biome,
            net.minecraft.core.BlockPos pos
    ) {
        return biome != null && pos != null
                ? biome.getPrecipitationAt(pos, 63)
                : net.minecraft.world.level.biome.Biome.Precipitation.NONE;
    }

    public static boolean customDataContains(net.minecraft.world.item.component.CustomData data, String key) {
        return data != null && key != null && data.copyTag().contains(key);
    }

    public static void setSecondsOnFire(Entity entity, int seconds) {
        if (entity != null) {
            entity.igniteForSeconds((float) seconds);
        }
    }

    public static double getMyRidingOffset(Entity entity) {
        return 0.0D;
    }

    public static boolean hasAttributeModifier(
            net.minecraft.world.entity.ai.attributes.AttributeInstance inst,
            net.minecraft.world.entity.ai.attributes.AttributeModifier mod
    ) {
        return inst != null && mod != null && inst.hasModifier(mod.id());
    }

    public static net.minecraft.resources.ResourceKey<Level> getRespawnDimension(
            net.minecraft.server.level.ServerPlayer player
    ) {
        if (player != null) {
            var cfg = player.getRespawnConfig();
            if (cfg != null && cfg.respawnData() != null && cfg.respawnData().dimension() != null) {
                return cfg.respawnData().dimension();
            }
        }
        return Level.OVERWORLD;
    }

    public static net.minecraft.core.BlockPos getRespawnPosition(
            net.minecraft.server.level.ServerPlayer player
    ) {
        if (player != null) {
            var cfg = player.getRespawnConfig();
            if (cfg != null && cfg.respawnData() != null) {
                return cfg.respawnData().pos();
            }
        }
        return null;
    }

    public static <T extends Entity> T spawnEntityWithPlayer(
            net.minecraft.world.entity.EntityType<T> type,
            net.minecraft.server.level.ServerLevel level,
            ItemStack stack,
            net.minecraft.world.entity.player.Player player,
            net.minecraft.core.BlockPos pos,
            net.minecraft.world.entity.EntitySpawnReason reason,
            boolean shouldOffsetY,
            boolean shouldOffsetYMore
    ) {
        return type != null && level != null
                ? type.spawn(level, stack, (LivingEntity) player, pos, reason, shouldOffsetY, shouldOffsetYMore)
                : null;
    }

    public static void noopSetCanPassDoors(
            net.minecraft.world.entity.ai.navigation.FlyingPathNavigation nav,
            boolean pass
    ) {
    }

    public static void setCanPassDoors(
            net.minecraft.world.entity.ai.navigation.PathNavigation nav,
            boolean pass
    ) {
        if (nav != null && nav.getNodeEvaluator() != null) {
            nav.getNodeEvaluator().setCanPassDoors(pass);
        }
    }

    public static boolean hasCommandPermission(
            net.minecraft.commands.CommandSourceStack src,
            int level
    ) {
        if (src == null) {
            return false;
        }
        if (level <= 0) {
            return true;
        }
        net.minecraft.server.permissions.Permission perm = switch (level) {
            case 1 -> net.minecraft.server.permissions.Permissions.COMMANDS_MODERATOR;
            case 2 -> net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER;
            case 3 -> net.minecraft.server.permissions.Permissions.COMMANDS_ADMIN;
            default -> net.minecraft.server.permissions.Permissions.COMMANDS_OWNER;
        };
        return src.permissions().hasPermission(perm);
    }

    public static ItemStack readFriendlyBufItem(net.minecraft.network.FriendlyByteBuf buf) {
        return ItemStack.EMPTY;
    }

    public static net.minecraft.network.FriendlyByteBuf writeFriendlyBufItem(
            net.minecraft.network.FriendlyByteBuf buf,
            ItemStack stack
    ) {
        return buf;
    }

    public static void noopExplosionExplode(net.minecraft.world.level.Explosion e) {
    }

    public static void noopExplosionFinalize(net.minecraft.world.level.Explosion e, boolean spawnParticles) {
    }

    public static net.minecraft.nbt.IntArrayTag nbtCreateUuid(java.util.UUID uuid) {
        return new net.minecraft.nbt.IntArrayTag(
                net.minecraft.core.UUIDUtil.uuidToIntArray(uuid != null ? uuid : new java.util.UUID(0L, 0L))
        );
    }

    public static java.util.UUID nbtLoadUuid(net.minecraft.nbt.Tag tag) {
        if (tag instanceof net.minecraft.nbt.IntArrayTag arr && arr.getAsIntArray().length == 4) {
            return net.minecraft.core.UUIDUtil.uuidFromIntArray(arr.getAsIntArray());
        }
        return new java.util.UUID(0L, 0L);
    }

    public static net.minecraft.nbt.Tag nbtWriteBlockPos(net.minecraft.core.BlockPos pos) {
        return pos != null
                ? new net.minecraft.nbt.IntArrayTag(new int[]{pos.getX(), pos.getY(), pos.getZ()})
                : new net.minecraft.nbt.IntArrayTag(new int[]{0, 0, 0});
    }

    public static java.util.Optional<net.minecraft.core.BlockPos> nbtReadBlockPos(
            net.minecraft.nbt.CompoundTag tag,
            String key
    ) {
        if (tag == null || key == null) {
            return java.util.Optional.empty();
        }
        int[] arr = tag.getIntArray(key).orElse(null);
        if (arr != null && arr.length >= 3) {
            return java.util.Optional.of(new net.minecraft.core.BlockPos(arr[0], arr[1], arr[2]));
        }
        var sub = tag.getCompound(key).orElse(null);
        if (sub != null && sub.contains("X") && sub.contains("Y") && sub.contains("Z")) {
            return java.util.Optional.of(new net.minecraft.core.BlockPos(
                    sub.getIntOr("X", 0),
                    sub.getIntOr("Y", 0),
                    sub.getIntOr("Z", 0)
            ));
        }
        return java.util.Optional.empty();
    }

    public static net.minecraft.world.phys.Vec3 readFriendlyBufVec3(net.minecraft.network.FriendlyByteBuf buf) {
        return buf != null
                ? new net.minecraft.world.phys.Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble())
                : net.minecraft.world.phys.Vec3.ZERO;
    }

    public static void writeFriendlyBufVec3(
            net.minecraft.network.FriendlyByteBuf buf,
            net.minecraft.world.phys.Vec3 vec
    ) {
        if (buf != null) {
            if (vec != null) {
                buf.writeDouble(vec.x);
                buf.writeDouble(vec.y);
                buf.writeDouble(vec.z);
            } else {
                buf.writeDouble(0.0D);
                buf.writeDouble(0.0D);
                buf.writeDouble(0.0D);
            }
        }
    }

    public static boolean canBeCollidedWithLegacy(Entity entity) {
        return entity != null && entity.canBeCollidedWith(null);
    }

    public static boolean shouldRiderSit(Entity entity) {
        return true;
    }

    public static void playerDisableShield(net.minecraft.world.entity.player.Player player) {
        if (player != null) {
            player.stopUsingItem();
        }
    }

    public static boolean goalUtilsMobRestricted(PathfinderMob mob, int radius) {
        return mob != null && net.minecraft.world.entity.ai.util.GoalUtils.mobRestricted(mob, (double) radius);
    }

    public static net.minecraft.core.BlockPos randomPosTowardDirection(
            PathfinderMob mob,
            int radius,
            net.minecraft.util.RandomSource rand,
            net.minecraft.core.BlockPos pos
    ) {
        if (mob == null || rand == null || pos == null) {
            return null;
        }
        return net.minecraft.world.entity.ai.util.RandomPos.generateRandomPosTowardDirection(mob, (double) radius, rand, pos);
    }

    public static void itemReleaseUsingVoid(
            net.minecraft.world.item.Item item,
            ItemStack stack,
            Level level,
            LivingEntity entity,
            int timeLeft
    ) {
        if (item != null) {
            item.releaseUsing(stack, level, entity, timeLeft);
        }
    }

    public static java.util.Optional<ItemStack> itemStackParseOptional(
            net.minecraft.core.HolderLookup.Provider provider,
            net.minecraft.nbt.Tag tag
    ) {
        if (tag == null) {
            return java.util.Optional.empty();
        }
        try {
            com.mojang.serialization.DynamicOps<net.minecraft.nbt.Tag> ops = provider != null
                    ? provider.createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE)
                    : net.minecraft.nbt.NbtOps.INSTANCE;
            return ItemStack.CODEC.parse(ops, tag).result();
        } catch (Throwable ignored) {
            return java.util.Optional.empty();
        }
    }

    public static net.minecraft.nbt.Tag mobEffectInstanceSave(net.minecraft.world.effect.MobEffectInstance inst) {
        if (inst == null) {
            return new net.minecraft.nbt.CompoundTag();
        }
        try {
            return net.minecraft.world.effect.MobEffectInstance.CODEC
                    .encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, inst)
                    .result()
                    .orElseGet(net.minecraft.nbt.CompoundTag::new);
        } catch (Throwable ignored) {
            return new net.minecraft.nbt.CompoundTag();
        }
    }

    public static net.minecraft.world.effect.MobEffectInstance mobEffectInstanceLoad(net.minecraft.nbt.CompoundTag tag) {
        if (tag == null) {
            return null;
        }
        try {
            return net.minecraft.world.effect.MobEffectInstance.CODEC
                    .parse(net.minecraft.nbt.NbtOps.INSTANCE, tag)
                    .result()
                    .orElse(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.FluidType fluidStateGetFluidType(
            net.minecraft.world.level.material.FluidState state
    ) {
        return state != null && !state.isEmpty()
                ? io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.FluidType.WATER
                : io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.FluidType.EMPTY;
    }

    public static boolean canSwimInFluidType(
            Entity entity,
            io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.FluidType type
    ) {
        return type != null && type != io.github.mcbridge.shim.forge.LegacyCapabilitiesAndRegistryBridge.FluidType.EMPTY;
    }

    public static boolean livingEntityCanAttack(
            LivingEntity self,
            LivingEntity target,
            net.minecraft.world.entity.ai.targeting.TargetingConditions conditions
    ) {
        if (self == null || target == null || !self.canAttack(target)) {
            return false;
        }
        if (conditions != null && self.level() instanceof net.minecraft.server.level.ServerLevel sl) {
            return conditions.test(sl, self, target);
        }
        return target.isAlive() && !target.isSpectator();
    }

    public static boolean neutralIsAngryAt(net.minecraft.world.entity.NeutralMob mob, LivingEntity target) {
        if (mob == null || target == null) {
            return false;
        }
        if (mob.level() instanceof net.minecraft.server.level.ServerLevel sl) {
            return mob.isAngryAt(target, sl);
        }
        return mob.isAngry() && mob.getTarget() == target;
    }

    public static boolean neutralIsAngryAtAllPlayers(
            net.minecraft.world.entity.NeutralMob mob,
            net.minecraft.world.level.Level level
    ) {
        if (mob != null && level instanceof net.minecraft.server.level.ServerLevel sl) {
            return mob.isAngryAtAllPlayers(sl);
        }
        return false;
    }

    public static void neutralPlayerDied(
            net.minecraft.world.entity.NeutralMob mob,
            net.minecraft.world.entity.player.Player player
    ) {
        if (mob != null && player != null && mob.level() instanceof net.minecraft.server.level.ServerLevel sl) {
            mob.playerDied(sl, player);
        }
    }

    public static int neutralGetRemainingAngerTime(net.minecraft.world.entity.NeutralMob mob) {
        if (mob == null) {
            return 0;
        }
        long endTime = mob.getPersistentAngerEndTime();
        if (endTime < 0L) {
            return 0;
        }
        net.minecraft.world.level.Level level = mob.level();
        long gameTime = level != null ? level.getGameTime() : 0L;
        return (int) Math.max(0L, Math.min(Integer.MAX_VALUE, endTime - gameTime));
    }

    public static void neutralSetRemainingAngerTime(net.minecraft.world.entity.NeutralMob mob, int ticks) {
        if (mob == null) {
            return;
        }
        if (ticks <= 0) {
            mob.setPersistentAngerEndTime(net.minecraft.world.entity.NeutralMob.NO_ANGER_END_TIME);
        } else {
            mob.setTimeToRemainAngry(ticks);
        }
    }

    public static long neutralGetAngerEndTime(net.minecraft.world.entity.NeutralMob mob, int remainingTicks) {
        if (remainingTicks <= 0) {
            return net.minecraft.world.entity.NeutralMob.NO_ANGER_END_TIME;
        }
        net.minecraft.world.level.Level level = mob != null ? mob.level() : null;
        long gameTime = level != null ? level.getGameTime() : 0L;
        return gameTime + remainingTicks;
    }

    public static int neutralToRemainingTicks(net.minecraft.world.entity.NeutralMob mob, long endTime) {
        if (endTime < 0L) {
            return 0;
        }
        net.minecraft.world.level.Level level = mob != null ? mob.level() : null;
        long gameTime = level != null ? level.getGameTime() : 0L;
        return (int) Math.max(0L, Math.min(Integer.MAX_VALUE, endTime - gameTime));
    }

    public static net.minecraft.world.entity.EntityReference<LivingEntity> uuidToEntityReference(java.util.UUID uuid) {
        return uuid != null ? net.minecraft.world.entity.EntityReference.of(uuid) : null;
    }

    public static java.util.UUID entityReferenceToUuid(net.minecraft.world.entity.EntityReference<?> ref) {
        return ref != null ? ref.getUUID() : null;
    }

    public static void neutralAddAngerSaveData(
            net.minecraft.world.entity.NeutralMob mob,
            net.minecraft.nbt.CompoundTag tag
    ) {
        if (mob == null || tag == null) {
            return;
        }
        tag.putInt("AngerTime", neutralGetRemainingAngerTime(mob));
        java.util.UUID target = entityReferenceToUuid(mob.getPersistentAngerTarget());
        if (target != null) {
            tag.put("AngryAt", nbtCreateUuid(target));
        }
    }

    public static void neutralReadAngerSaveData(
            net.minecraft.world.entity.NeutralMob mob,
            net.minecraft.world.level.Level level,
            net.minecraft.nbt.CompoundTag tag
    ) {
        if (mob == null || tag == null) {
            return;
        }
        int angerTime = tag.getIntOr("AngerTime", 0);
        neutralSetRemainingAngerTime(mob, angerTime);
        if (!tag.contains("AngryAt")) {
            mob.setPersistentAngerTarget(null);
            return;
        }
        net.minecraft.nbt.Tag rawTarget = tag.get("AngryAt");
        java.util.UUID uuid = nbtLoadUuid(rawTarget);
        if (uuid != null && (uuid.getMostSignificantBits() != 0L || uuid.getLeastSignificantBits() != 0L)) {
            mob.setPersistentAngerTarget(uuidToEntityReference(uuid));
            if (level instanceof net.minecraft.server.level.ServerLevel sl) {
                Entity found = sl.getEntity(uuid);
                if (found instanceof LivingEntity le) {
                    mob.setTarget(le);
                    if (found instanceof net.minecraft.world.entity.player.Player) {
                        mob.setLastHurtByMob(le);
                    }
                }
            }
        } else {
            mob.setPersistentAngerTarget(null);
        }
    }

    /**
     * Bridges pre-26.3 {@code LivingEntity.eat(Level, ItemStack)} onto MC 26.3
     * {@code Consumable.onConsume} / {@code FoodProperties.onConsume} + {@code ItemStack.consume}.
     */
    public static ItemStack livingEntityEat(LivingEntity entity, Level level, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return stack != null ? stack : ItemStack.EMPTY;
        }
        net.minecraft.world.item.component.Consumable consumable =
                stack.get(net.minecraft.core.component.DataComponents.CONSUMABLE);
        if (consumable != null && entity != null && level != null) {
            return consumable.onConsume(level, entity, stack);
        }
        net.minecraft.world.food.FoodProperties food =
                stack.get(net.minecraft.core.component.DataComponents.FOOD);
        return livingEntityEat(entity, level, stack, food);
    }

    /**
     * Bridges pre-26.3 {@code LivingEntity.eat(Level, ItemStack, FoodProperties)} onto MC 26.3
     * {@code FoodProperties.onConsume} + {@code ItemStack.consume}.
     */
    public static ItemStack livingEntityEat(
            LivingEntity entity,
            Level level,
            ItemStack stack,
            net.minecraft.world.food.FoodProperties food
    ) {
        if (stack == null || stack.isEmpty()) {
            return stack != null ? stack : ItemStack.EMPTY;
        }
        if (entity != null && level != null) {
            if (food != null) {
                food.onConsume(level, entity, stack, net.minecraft.world.item.component.Consumables.DEFAULT_FOOD);
            }
            stack.consume(1, entity);
        }
        return stack;
    }

    // ===================== v73: 1.19.4 COMMANDS, MOB EFFECT PACKET & ENCHANTMENTS =====================

    public static net.minecraft.commands.CommandSourceStack createCommandSourceStack(
            net.minecraft.commands.CommandSource source,
            net.minecraft.world.phys.Vec3 pos,
            net.minecraft.world.phys.Vec2 rot,
            net.minecraft.server.level.ServerLevel level,
            int permLevel,
            String name,
            net.minecraft.network.chat.Component displayName,
            net.minecraft.server.MinecraftServer server,
            Entity entity
    ) {
        net.minecraft.server.permissions.PermissionSet perms = permLevel > 0
                ? net.minecraft.server.permissions.PermissionSet.ALL_PERMISSIONS
                : net.minecraft.server.permissions.PermissionSet.NO_PERMISSIONS;
        return new net.minecraft.commands.CommandSourceStack(source, pos, rot, level, perms, server, entity);
    }

    public static int performPrefixedCommand(
            net.minecraft.commands.Commands commands,
            net.minecraft.commands.CommandSourceStack source,
            String command
    ) {
        if (commands != null && source != null && command != null) {
            commands.performPrefixedCommand(source, command);
            return 1;
        }
        return 0;
    }

    public static net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket createUpdateMobEffectPacket(
            int entityId,
            net.minecraft.world.effect.MobEffectInstance effect
    ) {
        return new net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket(entityId, effect, false);
    }

    public static boolean hasVanishingCurse(ItemStack stack) {
        return stack != null
                && !stack.isEmpty()
                && net.minecraft.world.item.enchantment.EnchantmentHelper.has(
                        stack,
                        net.minecraft.world.item.enchantment.EnchantmentEffectComponents.PREVENT_EQUIPMENT_DROP
                );
    }
}
