package dev.denismasterherobrine.animatio.dev;

import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.denismasterherobrine.animatio.anim.ik.IkChainConfig;
import dev.denismasterherobrine.animatio.anim.runtime.ControllerCommand;
import dev.denismasterherobrine.animatio.api.AnimatioApi;
import dev.denismasterherobrine.animatio.api.AnimationController;
import dev.denismasterherobrine.animatio.api.playable.AnimationRef;
import dev.denismasterherobrine.animatio.blockbench.GeoModelLoader;
import dev.denismasterherobrine.animatio.common.ControllerHolder;
import dev.denismasterherobrine.animatio.data.ServerModelRepository;
import dev.denismasterherobrine.animatio.event.CustomAnimationEvent;
import dev.denismasterherobrine.animatio.net.ControllerSyncPayload;
import io.netty.buffer.Unpooled;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Dev-only content and interactive commands for testing Animatio in Minecraft 26.3 Fabric.
 * <ul>
 *     <li>{@code /animatio_dev testall} — runs server verification checks and spawns the full showcase + IK Robot &amp; Monke IK</li>
 *     <li>{@code /animatio_dev ik spawn|walk|patrol|follow|stop|free|aim|weight} — interactive control for Robot IK</li>
 *     <li>{@code /animatio_dev monke spawn|walk|patrol|follow|stop|free|aim|weight} — interactive control for Monke IK Rig ({@code monke.glb})</li>
 *     <li>{@code /animatio_dev gecko spawn|wave} — GeckoLib showcase ({@link GeckoBotEntity}: GeckoLib asset folders, glowmask, {@code .mcmeta} textures)</li>
 * </ul>
 */
public final class AnimatioDev implements ModInitializer {
    public static final String MODID = "animatio_dev";
    public static final Identifier ROBOT_MODEL = Identifier.fromNamespaceAndPath(MODID, "robot");
    public static final Identifier MONKE_MODEL = Identifier.fromNamespaceAndPath(MODID, "monke");
    /** GeckoLib assets, loaded through {@code animatio/models/gecko_bot.geckolib.json}. */
    public static final Identifier GECKO_BOT_MODEL = Identifier.fromNamespaceAndPath(MODID, "gecko_bot");
    private static final ResourceKey<EntityType<?>> GECKO_BOT_KEY = key(Registries.ENTITY_TYPE, "gecko_bot");
    private static final ResourceKey<Item> GECKO_BOT_EGG_KEY = key(Registries.ITEM, "gecko_bot_spawn_egg");

    private static final ResourceKey<EntityType<?>> ROBOT_KEY = key(Registries.ENTITY_TYPE, "robot");
    private static final ResourceKey<EntityType<?>> MONKE_KEY = key(Registries.ENTITY_TYPE, "monke");
    private static final ResourceKey<Block> STATUE_KEY = key(Registries.BLOCK, "robot_statue");
    private static final ResourceKey<Item> STATUE_ITEM_KEY = key(Registries.ITEM, "robot_statue");
    private static final ResourceKey<Item> ROBOT_EGG_KEY = key(Registries.ITEM, "robot_spawn_egg");
    private static final ResourceKey<Item> MONKE_EGG_KEY = key(Registries.ITEM, "monke_spawn_egg");
    private static final ResourceKey<BlockEntityType<?>> STATUE_BE_KEY = key(Registries.BLOCK_ENTITY_TYPE, "robot_statue");

    public static final EntityType<RobotEntity> ROBOT = Registry.register(
            BuiltInRegistries.ENTITY_TYPE, ROBOT_KEY,
            EntityType.Builder.of(RobotEntity::new, MobCategory.CREATURE)
                    .sized(0.6f, 1.95f)
                    .clientTrackingRange(10)
                    .build(ROBOT_KEY));

    public static final EntityType<MonkeEntity> MONKE = Registry.register(
            BuiltInRegistries.ENTITY_TYPE, MONKE_KEY,
            EntityType.Builder.of(MonkeEntity::new, MobCategory.CREATURE)
                    .sized(0.8f, 1.6f)
                    .clientTrackingRange(10)
                    .build(MONKE_KEY));

    public static final EntityType<GeckoBotEntity> GECKO_BOT = Registry.register(
            BuiltInRegistries.ENTITY_TYPE, GECKO_BOT_KEY,
            EntityType.Builder.of(GeckoBotEntity::new, MobCategory.CREATURE)
                    .sized(0.6f, 1.7f)
                    .clientTrackingRange(10)
                    .build(GECKO_BOT_KEY));

    public static final Item GECKO_BOT_EGG = Registry.register(
            BuiltInRegistries.ITEM, GECKO_BOT_EGG_KEY,
            new SpawnEggItem(new Item.Properties().setId(GECKO_BOT_EGG_KEY).spawnEgg(GECKO_BOT)));

    public static final RobotStatueBlock STATUE = Registry.register(
            BuiltInRegistries.BLOCK, STATUE_KEY,
            new RobotStatueBlock(BlockBehaviour.Properties.of().setId(STATUE_KEY).strength(1f).noOcclusion()));

    public static final BlockItem STATUE_ITEM = Registry.register(
            BuiltInRegistries.ITEM, STATUE_ITEM_KEY,
            new BlockItem(STATUE, new Item.Properties().setId(STATUE_ITEM_KEY).useBlockDescriptionPrefix()));

    public static final Item ROBOT_EGG = Registry.register(
            BuiltInRegistries.ITEM, ROBOT_EGG_KEY,
            new SpawnEggItem(new Item.Properties().setId(ROBOT_EGG_KEY).spawnEgg(ROBOT)));

    public static final Item MONKE_EGG = Registry.register(
            BuiltInRegistries.ITEM, MONKE_EGG_KEY,
            new SpawnEggItem(new Item.Properties().setId(MONKE_EGG_KEY).spawnEgg(MONKE)));

    public static final BlockEntityType<RobotStatueBlockEntity> STATUE_BE = Registry.register(
            BuiltInRegistries.BLOCK_ENTITY_TYPE, STATUE_BE_KEY,
            FabricBlockEntityTypeBuilder.create(RobotStatueBlockEntity::new, STATUE).build());

    private static <T> ResourceKey<T> key(ResourceKey<Registry<T>> registry, String path) {
        return ResourceKey.create(registry, Identifier.fromNamespaceAndPath(MODID, path));
    }

    @Override
    public void onInitialize() {
        FabricDefaultAttributeRegistry.register(ROBOT, RobotEntity.createAttributes());
        FabricDefaultAttributeRegistry.register(MONKE, MonkeEntity.createAttributes());
        FabricDefaultAttributeRegistry.register(GECKO_BOT, GeckoBotEntity.createAttributes());

        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.SPAWN_EGGS).register(e -> {
            e.accept(ROBOT_EGG);
            e.accept(MONKE_EGG);
            e.accept(GECKO_BOT_EGG);
        });
        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS).register(e -> e.accept(STATUE_ITEM));

        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> registerCommands(dispatcher));

        AnimatioApi.bindModel(ROBOT, ROBOT_MODEL);
        AnimatioApi.bindModel(MONKE, MONKE_MODEL);
        AnimatioApi.bindModel(GECKO_BOT, GECKO_BOT_MODEL);
        AnimatioApi.bindModel(STATUE_BE, ROBOT_MODEL);

        // Forward-looking camera in the head (head bone looks backward along -Z, like every glTF camera)
        AnimatioApi.configureModel(ROBOT_MODEL, m -> m.socket("eye_camera", "head",
                new Matrix4f().translate(0f, 0.3f, 0.3f).rotateY((float) Math.PI)));

        AnimatioApi.registerEventHandler(Identifier.fromNamespaceAndPath(MODID, "hearts"), (ctx, data) -> {
            if (!(ctx.level() instanceof Level level)) return;
            Vector3f pos = new Vector3f();
            ctx.bonePosition("right_hand", pos);
            int count = data.isEmpty() ? 1 : Integer.parseInt(data);
            for (int i = 0; i < count; i++) {
                level.addParticle(ParticleTypes.HEART, pos.x + (i - count / 2.0) * 0.2, pos.y + 0.2, pos.z, 0, 0.05, 0);
            }
        });

        // GeckoLib instruction keyframes ("timeline" in .animation.json): gecko_bot's wave sends "sparks <count>"
        AnimatioApi.registerEventHandler(Identifier.parse(GeoModelLoader.INSTRUCTION_EVENT), (ctx, data) -> {
            if (!(ctx.level() instanceof Level level) || !data.startsWith("sparks")) return;
            Vector3f pos = new Vector3f();
            ctx.bonePosition("antenna_tip", pos);
            String[] parts = data.trim().split("\\s+");
            int count = parts.length > 1 ? Integer.parseInt(parts[1]) : 4;
            for (int i = 0; i < count; i++) {
                double a = i * (Math.PI * 2 / count);
                level.addParticle(ParticleTypes.ELECTRIC_SPARK, pos.x, pos.y, pos.z, Math.cos(a) * 0.15, 0.1, Math.sin(a) * 0.15);
            }
        });
    }

    private static void registerCommands(com.mojang.brigadier.CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("animatio_dev")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("spawn")
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 2000))
                                .executes(AnimatioDev::spawnGrid)))
                .then(Commands.literal("testall").executes(AnimatioDev::runTestAll))
                .then(Commands.literal("demo").executes(AnimatioDev::runTestAll))
                .then(buildMobBranch("ik", RobotEntity.class, "IK Robot", true,
                        (level, source, pos, lookAt) -> spawnControlledRobot(level, source, pos, lookAt)))
                .then(buildMobBranch("monke", MonkeEntity.class, "Monke IK", false,
                        (level, source, pos, lookAt) -> spawnControlledMonke(level, source, pos, lookAt)))
                .then(Commands.literal("gecko")
                        .then(Commands.literal("spawn").executes(ctx -> {
                            CommandSourceStack source = ctx.getSource();
                            Vec3 origin = source.getPosition();
                            GeckoBotEntity bot = spawnGeckoBot(source.getLevel(), origin.add(forwardVec(source).scale(3.0)), origin);
                            source.sendSuccess(() -> Component.literal("Spawned Gecko Bot at " + fmtVec(bot.position())
                                    + ". Right-click it or run /animatio_dev gecko wave"), true);
                            return 1;
                        }))
                        .then(Commands.literal("wave").executes(ctx -> {
                            CommandSourceStack source = ctx.getSource();
                            List<GeckoBotEntity> bots = source.getLevel().getEntitiesOfClass(GeckoBotEntity.class,
                                    AABB.ofSize(source.getPosition(), 64, 32, 64));
                            for (GeckoBotEntity bot : bots) AnimatioApi.controller(bot).play(GeckoBotEntity.WAVE,
                                    dev.denismasterherobrine.animatio.api.playback.PlayOptions.defaults().priority(5));
                            source.sendSuccess(() -> Component.literal("Gecko Bots waving: " + bots.size()), false);
                            return bots.size();
                        }))));
    }

    private static GeckoBotEntity spawnGeckoBot(ServerLevel level, Vec3 pos, Vec3 lookAt) {
        GeckoBotEntity bot = Objects.requireNonNull(GECKO_BOT.create(level, EntitySpawnReason.COMMAND));
        bot.snapTo(pos.x, pos.y, pos.z, yawFacing(pos, lookAt), 0f);
        bot.finalizeSpawn(level, level.getCurrentDifficultyAt(bot.blockPosition()), EntitySpawnReason.COMMAND, null);
        bot.setCustomName(Component.literal("Gecko Bot"));
        bot.setCustomNameVisible(true);
        level.addFreshEntity(bot);
        return bot;
    }

    @FunctionalInterface
    private interface MobSpawner<T extends ControllableIkMob> {
        T spawn(ServerLevel level, CommandSourceStack source, Vec3 pos, Vec3 lookAt);
    }

    private static <T extends ControllableIkMob> LiteralArgumentBuilder<CommandSourceStack> buildMobBranch(
            String literal, Class<T> mobClass, String label, boolean allowReach, MobSpawner<T> spawner) {
        List<String> armOptions = allowReach
                ? List.of("arm_r", "arm_l", "both", "reach_r", "reach_l")
                : List.of("arm_r", "arm_l", "both");

        return Commands.literal(literal)
                .then(Commands.literal("spawn").executes(ctx -> {
                    CommandSourceStack source = ctx.getSource();
                    Vec3 origin = source.getPosition();
                    Vec3 forward = forwardVec(source);
                    Vec3 spawnPos = origin.add(forward.scale(3.0));
                    T mob = spawner.spawn(source.getLevel(), source, new Vec3(spawnPos.x, origin.y, spawnPos.z), origin);
                    source.sendSuccess(() -> Component.literal("Spawned controllable " + label + " at "
                            + fmtVec(mob.position()) + ". Try: /animatio_dev " + literal + " walk ~4 ~ ~  or  /animatio_dev " + literal + " patrol"), true);
                    return 1;
                }))
                .then(Commands.literal("walk")
                        .then(Commands.argument("target", Vec3Argument.vec3())
                                .executes(ctx -> cmdWalk(ctx, mobClass, label, 1.0))
                                .then(Commands.argument("speed", FloatArgumentType.floatArg(0.2f, 2.5f))
                                        .executes(ctx -> cmdWalk(ctx, mobClass, label, FloatArgumentType.getFloat(ctx, "speed"))))))
                .then(Commands.literal("patrol")
                        .executes(ctx -> cmdPatrol(ctx, mobClass, label, 6.0f, 1.0))
                        .then(Commands.argument("distance", FloatArgumentType.floatArg(2f, 32f))
                                .executes(ctx -> cmdPatrol(ctx, mobClass, label, FloatArgumentType.getFloat(ctx, "distance"), 1.0))
                                .then(Commands.argument("speed", FloatArgumentType.floatArg(0.2f, 2.5f))
                                        .executes(ctx -> cmdPatrol(ctx, mobClass, label,
                                                FloatArgumentType.getFloat(ctx, "distance"),
                                                FloatArgumentType.getFloat(ctx, "speed"))))))
                .then(Commands.literal("follow")
                        .executes(ctx -> cmdFollow(ctx, mobClass, label, 1.15))
                        .then(Commands.argument("speed", FloatArgumentType.floatArg(0.2f, 2.5f))
                                .executes(ctx -> cmdFollow(ctx, mobClass, label, FloatArgumentType.getFloat(ctx, "speed")))))
                .then(Commands.literal("stop").executes(ctx -> cmdStop(ctx, mobClass, label)))
                .then(Commands.literal("free").executes(ctx -> cmdFree(ctx, mobClass, label)))
                .then(Commands.literal("weight")
                        .then(Commands.argument("value", FloatArgumentType.floatArg(0f, 1f))
                                .executes(ctx -> cmdWeight(ctx, mobClass))))
                .then(Commands.literal("aim")
                        .then(Commands.literal("clear").executes(ctx -> cmdAimClear(ctx, mobClass, label)))
                        .then(Commands.argument("arms", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(armOptions, builder))
                                .then(Commands.literal("player").executes(ctx -> cmdAimPlayer(ctx, mobClass, label)))
                                .then(Commands.literal("pos")
                                        .then(Commands.argument("target", Vec3Argument.vec3())
                                                .executes(ctx -> cmdAimPos(ctx, mobClass, label))))));
    }

    private static int spawnGrid(CommandContext<CommandSourceStack> ctx) {
        int count = IntegerArgumentType.getInteger(ctx, "count");
        ServerLevel level = ctx.getSource().getLevel();
        Vec3 origin = ctx.getSource().getPosition();
        int side = (int) Math.ceil(Math.sqrt(count));
        int spawned = 0;
        for (int i = 0; i < count; i++) {
            double x = origin.x + (i % side - (side - 1) / 2.0) * 1.5;
            double z = origin.z + (i / side) * 1.5 + 4;
            RobotEntity robot = ROBOT.create(level, EntitySpawnReason.COMMAND);
            if (robot == null) continue;
            robot.snapTo(x, origin.y, z, level.getRandom().nextFloat() * 360f, 0f);
            robot.finalizeSpawn(level, level.getCurrentDifficultyAt(robot.blockPosition()), EntitySpawnReason.COMMAND, null);
            level.addFreshEntity(robot);
            spawned++;
        }
        int n = spawned;
        ctx.getSource().sendSuccess(() -> Component.literal("Spawned " + n + " robots"), true);
        return spawned;
    }

    private static int runTestAll(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        Vec3 origin = source.getPosition();
        Vec3 forward = forwardVec(source);
        Vec3 right = new Vec3(-forward.z, 0, forward.x);

        int passed = 0;
        int total = 6;
        try {
            var set = Objects.requireNonNull(ServerModelRepository.get(ROBOT_MODEL), "robot model missing");
            var walk = set.clip("walk");
            if (walk == null || !walk.loop() || walk.markers().size() != 2) throw new IllegalStateException("walk markers invalid");
            if (!(Objects.requireNonNull(set.clip("wave")).markers().getFirst().event() instanceof CustomAnimationEvent)) {
                throw new IllegalStateException("wave custom event missing");
            }
            if (set.ikChains().size() < 4) throw new IllegalStateException("expected 4 robot IK chains");
            passed++;
            source.sendSuccess(() -> Component.literal("[PASS] 1/6 Robot model & IK chains loaded (" + ROBOT_MODEL + ")"), false);
        } catch (Exception ex) {
            source.sendFailure(Component.literal("[FAIL] 1/6 Robot model check: " + ex.getMessage()));
        }

        try {
            var monkeSet = Objects.requireNonNull(ServerModelRepository.get(MONKE_MODEL), "monke model missing");
            if (monkeSet.ikChains().stream().filter(c -> c.kind() == IkChainConfig.Kind.TWO_BONE).count() < 2) {
                throw new IllegalStateException("expected two-bone arm_r & arm_l chains on monke");
            }
            if (monkeSet.look() == null) throw new IllegalStateException("expected head look-at on monke");
            passed++;
            source.sendSuccess(() -> Component.literal("[PASS] 2/6 Monke IK Rig loaded (" + MONKE_MODEL + ", bones=" + monkeSet.skeleton().size() + ")"), false);
        } catch (Exception ex) {
            source.sendFailure(Component.literal("[FAIL] 2/6 Monke check: " + ex.getMessage()));
        }

        try {
            Pig pig = Objects.requireNonNull(EntityTypes.PIG.create(level, EntitySpawnReason.COMMAND));
            pig.snapTo(origin.x, origin.y - 4, origin.z, 0f, 0f);
            level.addFreshEntity(pig);
            AnimatioApi.setModel(pig, ROBOT_MODEL);
            ControllerHolder holder = AnimatioApi.holder(pig);
            holder.refreshBinding();
            if (!ROBOT_MODEL.equals(holder.model())) throw new IllegalStateException("Pig binding failed");
            AnimationController ctl = AnimatioApi.controller(pig);
            ctl.setMorphWeight("chest", 0.5f);
            ctl.setIkTarget("arm_r", 0.4f, 1.4f, 0.5f);
            if (ctl.getParameter("morph:chest") != 0.5f || ctl.getParameter("ik:arm_r:x") != 0.4f) {
                throw new IllegalStateException("Synced morph/IK parameter mismatch");
            }
            passed++;
            source.sendSuccess(() -> Component.literal("[PASS] 3/6 Runtime model override & morph/IK parameters"), false);
            ctl.play(AnimationRef.of("jump").thenWaitSecs(0.2f).thenPlay(AnimationRef.of("fall")));
            List<ControllerCommand> snapshot = holder.controller().snapshot();
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
            ControllerSyncPayload payload = ControllerSyncPayload.forEntity(pig.getId(), holder.now(), snapshot);
            ControllerSyncPayload.STREAM_CODEC.encode(buf, payload);
            ControllerSyncPayload decoded = ControllerSyncPayload.STREAM_CODEC.decode(buf);
            if (!decoded.equals(payload)) throw new IllegalStateException("ControllerSyncPayload codec mismatch");
            passed++;
            source.sendSuccess(() -> Component.literal("[PASS] 4/6 Sequence timing & ControllerSyncPayload codec"), false);
            pig.discard();
        } catch (Exception ex) {
            source.sendFailure(Component.literal("[FAIL] Runtime/Network check: " + ex.getMessage()));
        }

        try {
            Vec3 statuePos = origin.add(forward.scale(6.0)).add(right.scale(-3.2));
            BlockPos bp = BlockPos.containing(statuePos.x, origin.y, statuePos.z);
            Direction facing = Direction.getApproximateNearest(-forward.x, 0, -forward.z);
            level.setBlockAndUpdate(bp, STATUE.defaultBlockState().setValue(RobotStatueBlock.FACING, facing));

            RobotEntity morphBot = spawnShowcaseRobot(level, origin.add(forward.scale(5.5)).add(right.scale(-1.2)), origin, true);
            morphBot.setCustomName(Component.literal("Morph + Gear Robot"));
            morphBot.setCustomNameVisible(true);
            morphBot.setManualStay();
            AnimationController morphCtl = morphBot.animationController();
            morphCtl.setMorphWeight("antenna", 1.0f);
            morphCtl.setMorphWeight("chest", 1.0f);
            morphCtl.play(RobotEntity.WAVE.looping());

            Husk husk = EntityTypes.HUSK.create(level, EntitySpawnReason.COMMAND);
            if (husk != null) {
                Vec3 hp = origin.add(forward.scale(5.5)).add(right.scale(3.4));
                husk.snapTo(hp.x, origin.y, hp.z, yawFacing(hp, origin), 0f);
                husk.setNoAi(true);
                husk.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
                husk.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_AXE));
                husk.setCustomName(Component.literal("Husk Override"));
                husk.setCustomNameVisible(true);
                level.addFreshEntity(husk);
            }

            RobotEntity ikBot = spawnControlledRobot(level, source, origin.add(forward.scale(3.6)).add(right.scale(0.8)), origin);
            MonkeEntity monke = spawnControlledMonke(level, source, origin.add(forward.scale(3.6)).add(right.scale(-0.6)), origin);
            passed++;
            source.sendSuccess(() -> Component.literal("[PASS] 5/6 Showcase spawned: "
                    + ikBot.getName().getString() + " & " + monke.getName().getString()), false);
        } catch (Exception ex) {
            source.sendFailure(Component.literal("[FAIL] 5/6 Showcase spawn: " + ex.getMessage()));
        }

        try {
            var gecko = Objects.requireNonNull(ServerModelRepository.get(GECKO_BOT_MODEL), "gecko_bot model missing");
            var idle = Objects.requireNonNull(gecko.clip(GeckoBotEntity.IDLE.name()), "idle clip missing");
            var wave = Objects.requireNonNull(gecko.clip(GeckoBotEntity.WAVE.name()), "wave clip missing");
            if (gecko.clip(GeckoBotEntity.WALK.name()) == null) throw new IllegalStateException("walk clip missing");
            if (!idle.loop() || wave.loop()) throw new IllegalStateException("GeckoLib loop flags not applied");
            // 1 sound + 3 particle + 1 instruction keyframe
            if (wave.markers().size() != 5) throw new IllegalStateException("expected 5 wave events, got " + wave.markers().size());
            GeckoBotEntity bot = spawnGeckoBot(level, origin.add(forward.scale(3.6)).add(right.scale(2.2)), origin);
            AnimatioApi.controller(bot).play(GeckoBotEntity.WAVE, dev.denismasterherobrine.animatio.api.playback.PlayOptions.defaults().priority(5));
            passed++;
            source.sendSuccess(() -> Component.literal("[PASS] 6/6 GeckoLib model loaded (" + GECKO_BOT_MODEL + ", bones="
                    + gecko.skeleton().size() + ", clips=" + gecko.clips().size() + ") and Gecko Bot spawned"), false);
        } catch (Exception ex) {
            source.sendFailure(Component.literal("[FAIL] 6/6 GeckoLib check: " + ex.getMessage()));
        }

        int finalPassed = passed;
        source.sendSuccess(() -> Component.literal("Dev tests: " + finalPassed + "/" + total
                + " passed. Commands: /animatio_dev ik ...  |  /animatio_dev monke walk|patrol|follow|stop|aim  |  /animatio_dev gecko spawn|wave"), false);
        return finalPassed == total ? 1 : 0;
    }

    private static RobotEntity spawnShowcaseRobot(ServerLevel level, Vec3 pos, Vec3 lookAt, boolean equip) {
        RobotEntity robot = Objects.requireNonNull(ROBOT.create(level, EntitySpawnReason.COMMAND));
        robot.snapTo(pos.x, pos.y, pos.z, yawFacing(pos, lookAt), 0f);
        robot.finalizeSpawn(level, level.getCurrentDifficultyAt(robot.blockPosition()), EntitySpawnReason.COMMAND, null);
        if (equip) {
            robot.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.GOLDEN_HELMET));
            robot.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
        }
        level.addFreshEntity(robot);
        return robot;
    }

    private static RobotEntity spawnControlledRobot(ServerLevel level, CommandSourceStack source, Vec3 pos, Vec3 lookAt) {
        RobotEntity bot = spawnShowcaseRobot(level, pos, lookAt, true);
        bot.setIkDemo(true);
        bot.setCustomName(Component.literal("IK Robot"));
        bot.setCustomNameVisible(true);
        bot.setManualStay();
        if (source.getEntity() instanceof ServerPlayer player) {
            bot.aimAtPlayer(ControllableIkMob.IkArms.RIGHT, player.getUUID());
        } else {
            bot.aimAtWorldPoint(ControllableIkMob.IkArms.RIGHT, pos.add(0.5, 1.6, 1.0));
        }
        return bot;
    }

    private static MonkeEntity spawnControlledMonke(ServerLevel level, CommandSourceStack source, Vec3 pos, Vec3 lookAt) {
        MonkeEntity monke = Objects.requireNonNull(MONKE.create(level, EntitySpawnReason.COMMAND));
        monke.snapTo(pos.x, pos.y, pos.z, yawFacing(pos, lookAt), 0f);
        monke.finalizeSpawn(level, level.getCurrentDifficultyAt(monke.blockPosition()), EntitySpawnReason.COMMAND, null);
        monke.setIkDemo(true);
        monke.setCustomName(Component.literal("Monke IK"));
        monke.setCustomNameVisible(true);
        monke.setManualStay();
        level.addFreshEntity(monke);
        if (source.getEntity() instanceof ServerPlayer player) {
            monke.aimAtPlayer(ControllableIkMob.IkArms.BOTH, player.getUUID());
        } else {
            monke.aimAtWorldPoint(ControllableIkMob.IkArms.BOTH, pos.add(0.0, 1.4, 1.2));
        }
        return monke;
    }

    private static <T extends ControllableIkMob> int cmdWalk(CommandContext<CommandSourceStack> ctx, Class<T> mobClass,
                                                             String label, double speed) {
        List<T> mobs = findMobs(ctx.getSource(), mobClass, label);
        if (mobs.isEmpty()) return 0;
        Vec3 target = Vec3Argument.getVec3(ctx, "target");
        for (T mob : mobs) mob.walkTo(target, speed);
        ctx.getSource().sendSuccess(() -> Component.literal(label + " (" + mobs.size() + ") walking to "
                + fmtVec(target) + " at speed " + speed), false);
        return mobs.size();
    }

    private static <T extends ControllableIkMob> int cmdPatrol(CommandContext<CommandSourceStack> ctx, Class<T> mobClass,
                                                               String label, float distance, double speed) {
        List<T> mobs = findMobs(ctx.getSource(), mobClass, label);
        if (mobs.isEmpty()) return 0;
        Vec3 forward = forwardVec(ctx.getSource());
        for (T mob : mobs) {
            Vec3 a = mob.position();
            Vec3 b = a.add(forward.scale(distance));
            mob.startPatrol(a, b, speed);
        }
        ctx.getSource().sendSuccess(() -> Component.literal(label + " patrolling " + distance + "m at speed " + speed), false);
        return mobs.size();
    }

    private static <T extends ControllableIkMob> int cmdFollow(CommandContext<CommandSourceStack> ctx, Class<T> mobClass,
                                                               String label, double speed) throws CommandSyntaxException {
        List<T> mobs = findMobs(ctx.getSource(), mobClass, label);
        if (mobs.isEmpty()) return 0;
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        for (T mob : mobs) mob.followPlayer(player.getUUID(), speed);
        ctx.getSource().sendSuccess(() -> Component.literal(label + " following " + player.getName().getString()), false);
        return mobs.size();
    }

    private static <T extends ControllableIkMob> int cmdStop(CommandContext<CommandSourceStack> ctx, Class<T> mobClass, String label) {
        List<T> mobs = findMobs(ctx.getSource(), mobClass, label);
        if (mobs.isEmpty()) return 0;
        for (T mob : mobs) mob.setManualStay();
        ctx.getSource().sendSuccess(() -> Component.literal("Stopped " + label), false);
        return mobs.size();
    }

    private static <T extends ControllableIkMob> int cmdFree(CommandContext<CommandSourceStack> ctx, Class<T> mobClass, String label) {
        List<T> mobs = findMobs(ctx.getSource(), mobClass, label);
        if (mobs.isEmpty()) return 0;
        for (T mob : mobs) mob.setFreeAi();
        ctx.getSource().sendSuccess(() -> Component.literal("Released " + label + " to free AI"), false);
        return mobs.size();
    }

    private static <T extends ControllableIkMob> int cmdWeight(CommandContext<CommandSourceStack> ctx, Class<T> mobClass) {
        List<T> mobs = findMobs(ctx.getSource(), mobClass, mobClass.getSimpleName());
        if (mobs.isEmpty()) return 0;
        float w = FloatArgumentType.getFloat(ctx, "value");
        for (T mob : mobs) mob.setIkWeightAll(w);
        ctx.getSource().sendSuccess(() -> Component.literal("Set IK weight = " + w), false);
        return mobs.size();
    }

    private static <T extends ControllableIkMob> int cmdAimPlayer(CommandContext<CommandSourceStack> ctx, Class<T> mobClass,
                                                                  String label) throws CommandSyntaxException {
        ControllableIkMob.IkArms arms = parseArms(ctx);
        if (arms == null) return 0;
        List<T> mobs = findMobs(ctx.getSource(), mobClass, label);
        if (mobs.isEmpty()) return 0;
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        for (T mob : mobs) mob.aimAtPlayer(arms, player.getUUID());
        ctx.getSource().sendSuccess(() -> Component.literal(label + " IK aiming (" + arms.id() + ") at " + player.getName().getString()), false);
        return mobs.size();
    }

    private static <T extends ControllableIkMob> int cmdAimPos(CommandContext<CommandSourceStack> ctx, Class<T> mobClass, String label) {
        ControllableIkMob.IkArms arms = parseArms(ctx);
        if (arms == null) return 0;
        List<T> mobs = findMobs(ctx.getSource(), mobClass, label);
        if (mobs.isEmpty()) return 0;
        Vec3 target = Vec3Argument.getVec3(ctx, "target");
        for (T mob : mobs) mob.aimAtWorldPoint(arms, target);
        ctx.getSource().sendSuccess(() -> Component.literal(label + " IK aiming (" + arms.id() + ") at " + fmtVec(target)), false);
        return mobs.size();
    }

    private static <T extends ControllableIkMob> int cmdAimClear(CommandContext<CommandSourceStack> ctx, Class<T> mobClass, String label) {
        List<T> mobs = findMobs(ctx.getSource(), mobClass, label);
        if (mobs.isEmpty()) return 0;
        for (T mob : mobs) mob.clearIkAim();
        ctx.getSource().sendSuccess(() -> Component.literal("Cleared IK aiming on " + label), false);
        return mobs.size();
    }

    private static @org.jetbrains.annotations.Nullable ControllableIkMob.IkArms parseArms(CommandContext<CommandSourceStack> ctx) {
        String raw = StringArgumentType.getString(ctx, "arms");
        ControllableIkMob.IkArms arms = ControllableIkMob.IkArms.parse(raw);
        if (arms == null) {
            ctx.getSource().sendFailure(Component.literal("Unknown arms '" + raw + "' (expected arm_r, arm_l, both, reach_r, reach_l)"));
        }
        return arms;
    }

    private static <T extends ControllableIkMob> List<T> findMobs(CommandSourceStack source, Class<T> mobClass, String label) {
        ServerLevel level = source.getLevel();
        Vec3 origin = source.getPosition();
        AABB box = new AABB(origin.x - 64, origin.y - 32, origin.z - 64, origin.x + 64, origin.y + 32, origin.z + 64);
        List<T> demo = level.getEntitiesOfClass(mobClass, box, ControllableIkMob::isIkDemo);
        if (!demo.isEmpty()) return demo;

        List<T> nearest = level.getEntitiesOfClass(mobClass, box);
        nearest.sort(Comparator.comparingDouble(r -> r.distanceToSqr(origin)));
        if (nearest.isEmpty()) {
            source.sendFailure(Component.literal("No " + label + " nearby. Spawn one first."));
            return List.of();
        }
        return List.of(nearest.getFirst());
    }

    private static Vec3 forwardVec(CommandSourceStack source) {
        return source.getEntity() != null
                ? Vec3.directionFromRotation(0f, source.getEntity().getYRot()).normalize()
                : new Vec3(0, 0, 1);
    }

    private static float yawFacing(Vec3 from, Vec3 to) {
        double dx = to.x - from.x, dz = to.z - from.z;
        return (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
    }

    private static String fmtVec(Vec3 v) {
        return String.format(java.util.Locale.ROOT, "(%.1f, %.1f, %.1f)", v.x, v.y, v.z);
    }
}
