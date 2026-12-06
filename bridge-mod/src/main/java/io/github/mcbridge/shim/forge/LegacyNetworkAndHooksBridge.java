package io.github.mcbridge.shim.forge;

import net.fabricmc.api.EnvType;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BaseSpawner;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.SpawnData;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Collection;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Runtime bridge for Forge/NeoForge networking ({@code PacketDistributor},
 * {@code ClientPacketDistributor}, {@code IPayloadContext}), server lifecycle hooks
 * ({@code ServerLifecycleHooks}), and common hook dispatch ({@code EventHooks} / {@code ForgeEventFactory}).
 */
public final class LegacyNetworkAndHooksBridge {

    private LegacyNetworkAndHooksBridge() {}

    /** Stand-in for {@code net.neoforged.neoforge.server.ServerLifecycleHooks}. */
    public static final class ServerLifecycleHooks {
        private static volatile MinecraftServer currentServer;

        private ServerLifecycleHooks() {}

        public static void setCurrentServer(MinecraftServer server) {
            currentServer = server;
        }

        public static MinecraftServer getCurrentServer() {
            return currentServer;
        }
    }

    /** Interface stand-in for {@code net.neoforged.neoforge.network.handling.IPayloadContext}. */
    public interface IPayloadContext {
        CompletableFuture<Void> enqueueWork(Runnable task);

        <T> CompletableFuture<T> enqueueWork(Supplier<T> task);

        PacketFlow flow();

        void handle(CustomPacketPayload payload);

        Player player();

        void reply(CustomPacketPayload payload);
    }

    /** Stand-in for {@code net.neoforged.neoforge.network.PacketDistributor} & Forge 1.20.1 {@code PacketDistributor}. */
    public static final class PacketDistributor<T> {
        public static final PacketDistributor<ServerPlayer> PLAYER = new PacketDistributor<>();
        public static final PacketDistributor<Void> ALL = new PacketDistributor<>();
        public static final PacketDistributor<Entity> TRACKING_ENTITY = new PacketDistributor<>();
        public static final PacketDistributor<Entity> TRACKING_ENTITY_AND_SELF = new PacketDistributor<>();
        public static final PacketDistributor<Object> TRACKING_CHUNK = new PacketDistributor<>();
        public static final PacketDistributor<Object> NEAR = new PacketDistributor<>();
        public static final PacketDistributor<Object> DIMENSION = new PacketDistributor<>();

        private PacketDistributor() {}

        public PacketTarget with(Supplier<T> target) {
            return PacketTarget.ALL;
        }

        public PacketTarget noArg() {
            return PacketTarget.ALL;
        }

        public static void sendToAllPlayers(CustomPacketPayload payload, CustomPacketPayload... payloads) {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server == null) {
                return;
            }
            sendToPlayers(PlayerLookup.all(server), payload, payloads);
        }

        public static void sendToPlayer(ServerPlayer player, CustomPacketPayload payload, CustomPacketPayload... payloads) {
            if (player == null) {
                return;
            }
            sendSingle(player, payload);
            if (payloads != null) {
                for (CustomPacketPayload extra : payloads) {
                    sendSingle(player, extra);
                }
            }
        }

        public static void sendToPlayersNear(
                ServerLevel level,
                ServerPlayer excluded,
                double x,
                double y,
                double z,
                double radius,
                CustomPacketPayload payload,
                CustomPacketPayload... payloads
        ) {
            if (level == null) {
                return;
            }
            for (ServerPlayer player : PlayerLookup.around(level, new Vec3(x, y, z), radius)) {
                if (player != excluded) {
                    sendToPlayer(player, payload, payloads);
                }
            }
        }

        public static void sendToPlayersTrackingChunk(
                ServerLevel level,
                ChunkPos pos,
                CustomPacketPayload payload,
                CustomPacketPayload... payloads
        ) {
            if (level == null || pos == null) {
                return;
            }
            sendToPlayers(PlayerLookup.tracking(level, pos), payload, payloads);
        }

        public static void sendToPlayersTrackingEntity(
                Entity entity,
                CustomPacketPayload payload,
                CustomPacketPayload... payloads
        ) {
            if (entity == null || entity.level().isClientSide()) {
                return;
            }
            sendToPlayers(PlayerLookup.tracking(entity), payload, payloads);
        }

        public static void sendToPlayersTrackingEntityAndSelf(
                Entity entity,
                CustomPacketPayload payload,
                CustomPacketPayload... payloads
        ) {
            if (entity == null || entity.level().isClientSide()) {
                return;
            }
            Collection<ServerPlayer> trackers = PlayerLookup.tracking(entity);
            sendToPlayers(trackers, payload, payloads);
            if (entity instanceof ServerPlayer self && !trackers.contains(self)) {
                sendToPlayer(self, payload, payloads);
            }
        }

        public static void sendToServer(CustomPacketPayload payload, CustomPacketPayload... payloads) {
            ClientPacketDistributor.sendToServer(payload, payloads);
        }

        private static void sendToPlayers(
                Collection<ServerPlayer> players,
                CustomPacketPayload payload,
                CustomPacketPayload... payloads
        ) {
            for (ServerPlayer player : players) {
                sendToPlayer(player, payload, payloads);
            }
        }

        private static void sendSingle(ServerPlayer player, CustomPacketPayload payload) {
            if (player == null || payload == null) {
                return;
            }
            try {
                if (ServerPlayNetworking.canSend(player, payload.type())) {
                    ServerPlayNetworking.send(player, payload);
                }
            } catch (Throwable ignored) {
                // Channel may not have been bridged into Fabric PayloadTypeRegistry yet.
            }
        }
    }

    /** Stand-in for {@code net.neoforged.neoforge.client.network.ClientPacketDistributor}. */
    public static final class ClientPacketDistributor {
        private ClientPacketDistributor() {}

        public static void sendToServer(CustomPacketPayload payload, CustomPacketPayload... payloads) {
            try {
                if (FabricLoader.getInstance().getEnvironmentType() != EnvType.CLIENT) {
                    return;
                }
            } catch (Throwable ignored) {
                return;
            }
            ClientOnly.send(payload);
            if (payloads != null) {
                for (CustomPacketPayload extra : payloads) {
                    ClientOnly.send(extra);
                }
            }
        }

        private static final class ClientOnly {
            static void send(CustomPacketPayload payload) {
                if (payload == null) {
                    return;
                }
                try {
                    if (ClientPlayNetworking.canSend(payload.type())) {
                        ClientPlayNetworking.send(payload);
                    }
                } catch (Throwable ignored) {
                    // Client connection unavailable or payload not registered.
                }
            }
        }
    }

    /** Stand-in for {@code net.neoforged.neoforge.event.EventHooks} and {@code ForgeEventFactory}. */
    public static final class EventHooks {
        private EventHooks() {}

        public static boolean canEntityGrief(ServerLevel level, Entity entity) {
            if (level == null) {
                return true;
            }
            if (entity instanceof Player) {
                return true;
            }
            try {
                Boolean allowed = level.getGameRules().get(GameRules.MOB_GRIEFING);
                return allowed == null || allowed;
            } catch (Throwable ignored) {
                return true;
            }
        }

        public static boolean canLivingConvert(
                LivingEntity entity,
                EntityType<? extends LivingEntity> outcome,
                Consumer<Integer> timer
        ) {
            return true;
        }

        public static boolean checkSpawnPositionSpawner(
                Mob mob,
                ServerLevelAccessor level,
                EntitySpawnReason spawnType,
                SpawnData spawnData,
                BaseSpawner spawner
        ) {
            return true;
        }

        public static boolean doPlayerHarvestCheck(Player player, BlockState state, BlockGetter level, BlockPos pos) {
            if (player == null || state == null) {
                return false;
            }
            return !state.requiresCorrectToolForDrops() || player.hasCorrectToolForDrops(state);
        }

        public static SpawnGroupData finalizeMobSpawn(
                Mob mob,
                ServerLevelAccessor level,
                DifficultyInstance difficulty,
                EntitySpawnReason spawnType,
                SpawnGroupData spawnData
        ) {
            return mob != null ? mob.finalizeSpawn(level, difficulty, spawnType, spawnData) : spawnData;
        }

        public static int getExperienceDrop(LivingEntity entity, Player attackingPlayer, int originalExperience) {
            return originalExperience;
        }

        public static boolean onAnimalTame(Animal animal, Player tamer) {
            return false;
        }

        public static int onArrowLoose(ItemStack stack, Level level, Player player, int charge, boolean hasAmmo) {
            return charge;
        }

        public static boolean onEffectRemoved(LivingEntity entity, MobEffectInstance effect) {
            return false;
        }

        public static boolean onEntityDestroyBlock(LivingEntity entity, BlockPos pos, BlockState state) {
            return true;
        }

        public static boolean onEntityStruckByLightning(Entity entity, LightningBolt bolt) {
            return false;
        }

        public static void onLivingConvert(LivingEntity entity, LivingEntity outcome) {
            // No-op hook fallback.
        }

        public static boolean onPotionAttemptBrew(NonNullList<ItemStack> stacks) {
            return false;
        }

        public static void onPotionBrewed(NonNullList<ItemStack> stacks) {
            // No-op hook fallback.
        }

        public static boolean onProjectileImpact(Projectile projectile, HitResult ray) {
            return false;
        }

        public static boolean getMobGriefingEvent(Level level, Entity entity) {
            return true;
        }

        public static SpawnGroupData onFinalizeSpawn(
                Mob mob,
                ServerLevelAccessor level,
                DifficultyInstance difficulty,
                EntitySpawnReason reason,
                SpawnGroupData groupData,
                net.minecraft.nbt.CompoundTag tag
        ) {
            return io.github.mcbridge.shim.mc.LegacyEntityBridge.finalizeSpawn(
                    mob, level, difficulty, reason, groupData, tag
            );
        }

        public static LegacyGameplayEventsBridge.EntityTeleportEvent.EnderEntity onEnderTeleport(
                LivingEntity entity,
                double targetX,
                double targetY,
                double targetZ
        ) {
            return new LegacyGameplayEventsBridge.EntityTeleportEvent.EnderEntity(entity, targetX, targetY, targetZ);
        }

        public static boolean checkMobDespawn(Mob mob) {
            return false;
        }

        public static void onPlayerDestroyItem(Player player, ItemStack stack, net.minecraft.world.InteractionHand hand) {
        }
    }

    public static boolean isClientbound(PacketFlow flow) {
        return flow == PacketFlow.CLIENTBOUND;
    }

    public static void sendToServer(
            net.minecraft.client.multiplayer.ClientPacketListener listener,
            CustomPacketPayload payload
    ) {
        if (listener == null || payload == null) {
            return;
        }
        ClientPacketDistributor.sendToServer(payload);
    }

    // ===================== FORGE 1.20.1 NETWORKING (SimpleChannel, NetworkRegistry, NetworkHooks) =====================

    public enum NetworkDirection {
        PLAY_TO_CLIENT,
        PLAY_TO_SERVER,
        LOGIN_TO_CLIENT,
        LOGIN_TO_SERVER;

        public LegacyCapabilitiesAndRegistryBridge.LogicalSide getOriginationSide() {
            return (this == PLAY_TO_CLIENT || this == LOGIN_TO_CLIENT)
                    ? LegacyCapabilitiesAndRegistryBridge.LogicalSide.SERVER
                    : LegacyCapabilitiesAndRegistryBridge.LogicalSide.CLIENT;
        }

        public LegacyCapabilitiesAndRegistryBridge.LogicalSide getReceptionSide() {
            return (this == PLAY_TO_CLIENT || this == LOGIN_TO_CLIENT)
                    ? LegacyCapabilitiesAndRegistryBridge.LogicalSide.CLIENT
                    : LegacyCapabilitiesAndRegistryBridge.LogicalSide.SERVER;
        }
    }

    public static final class PlayMessages {
        private PlayMessages() {}

        public static class SpawnEntity {
            private Entity entity;
            public SpawnEntity() {}
            public SpawnEntity(Entity entity) { this.entity = entity; }
            public Entity getEntity() { return entity; }
            public EntityType<?> getType() { return entity != null ? entity.getType() : null; }
            public double getPosX() { return entity != null ? entity.getX() : 0.0; }
            public double getPosY() { return entity != null ? entity.getY() : 0.0; }
            public double getPosZ() { return entity != null ? entity.getZ() : 0.0; }
            public FriendlyByteBuf getAdditionalData() { return null; }
        }
    }

    public static class NetworkEvent {
        public static class Context {
            private final NetworkDirection direction;
            private final ServerPlayer sender;
            public Context(NetworkDirection dir, ServerPlayer sender) {
                this.direction = dir != null ? dir : NetworkDirection.PLAY_TO_SERVER;
                this.sender = sender;
            }
            public CompletableFuture<Void> enqueueWork(Runnable task) {
                if (task != null) {
                    task.run();
                }
                return CompletableFuture.completedFuture(null);
            }
            public void setPacketHandled(boolean handled) {}
            public NetworkDirection getDirection() { return direction; }
            public ServerPlayer getSender() { return sender; }
            public Player getPlayer() { return sender; }
        }
    }

    public static final class PacketTarget {
        public static final PacketTarget ALL = new PacketTarget();
    }

    public static final class IndexedMessageCodec {}
    public static final class IndexedMessageCodecMessageHandler<M> {}

    public static class SimpleChannel {
        private final Identifier channelName;

        public SimpleChannel(Identifier name) {
            this.channelName = name;
        }

        public Identifier getName() {
            return channelName;
        }

        public <MSG> IndexedMessageCodecMessageHandler<MSG> registerMessage(
                int index,
                Class<MSG> messageType,
                BiConsumer<MSG, FriendlyByteBuf> encoder,
                Function<FriendlyByteBuf, MSG> decoder,
                BiConsumer<MSG, Supplier<NetworkEvent.Context>> consumer
        ) {
            return new IndexedMessageCodecMessageHandler<>();
        }

        public <MSG> IndexedMessageCodecMessageHandler<MSG> registerMessage(
                int index,
                Class<MSG> messageType,
                BiConsumer<MSG, FriendlyByteBuf> encoder,
                Function<FriendlyByteBuf, MSG> decoder,
                BiConsumer<MSG, Supplier<NetworkEvent.Context>> consumer,
                Optional<NetworkDirection> direction
        ) {
            return new IndexedMessageCodecMessageHandler<>();
        }

        public <MSG> void sendToServer(MSG message) {}
        public <MSG> void sendToPlayer(MSG message, ServerPlayer player) {}
        public <MSG> void sendTo(MSG message, Connection manager, NetworkDirection direction) {}
        public <MSG> void send(PacketTarget target, MSG message) {}
        public <MSG> void send(Object target, MSG message) {}
        public <MSG> void reply(MSG msg, NetworkEvent.Context ctx) {}
        public <MSG> Packet<?> toVanillaPacket(MSG msg, NetworkDirection direction) { return null; }
    }

    public static final class NetworkRegistry {
        private NetworkRegistry() {}

        public static SimpleChannel newSimpleChannel(
                Identifier name,
                Supplier<String> networkProtocolVersion,
                Predicate<String> clientAcceptedVersions,
                Predicate<String> serverAcceptedVersions
        ) {
            return new SimpleChannel(name);
        }

        public static final class ChannelBuilder {
            private Identifier name;

            public static ChannelBuilder named(Identifier name) {
                ChannelBuilder b = new ChannelBuilder();
                b.name = name;
                return b;
            }

            public ChannelBuilder networkProtocolVersion(Supplier<String> version) { return this; }
            public ChannelBuilder clientAcceptedVersions(Predicate<String> pred) { return this; }
            public ChannelBuilder serverAcceptedVersions(Predicate<String> pred) { return this; }
            public SimpleChannel simpleChannel() { return new SimpleChannel(name); }
        }
    }

    public static final class NetworkHooks {
        private NetworkHooks() {}
        public static Packet<?> getEntitySpawningPacket(Entity entity) { return null; }
        public static void openScreen(ServerPlayer player, MenuProvider containerSupplier) {}
        public static void openScreen(ServerPlayer player, MenuProvider containerSupplier, BlockPos pos) {}
        public static void openScreen(ServerPlayer player, MenuProvider containerSupplier, Consumer<FriendlyByteBuf> extraDataWriter) {}
        public static boolean isVanillaConnection(Connection manager) { return true; }
    }
}
