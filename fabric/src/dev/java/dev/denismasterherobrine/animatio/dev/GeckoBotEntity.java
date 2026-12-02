package dev.denismasterherobrine.animatio.dev;

import dev.denismasterherobrine.animatio.api.AnimatioApi;
import dev.denismasterherobrine.animatio.api.AnimationController;
import dev.denismasterherobrine.animatio.api.playable.AnimationRef;
import dev.denismasterherobrine.animatio.api.playback.PlayOptions;
import dev.denismasterherobrine.animatio.api.playback.TransitionConfig;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * GeckoLib showcase mob. Its model is a plain GeckoLib asset set, kept where a GeckoLib mod keeps it:
 * <pre>
 *   assets/animatio_dev/geo/gecko_bot.geo.json                    Bedrock geometry (bones, box UV, a locator)
 *   assets/animatio_dev/animations/gecko_bot.animation.json       idle / walk / wave clips with GeckoLib easings,
 *                                                                 Catmull-Rom keys, sound, particle and instruction keys
 *   assets/animatio_dev/textures/entity/gecko_bot.png (+.mcmeta)  2-frame sheet: the eyes blink
 *   assets/animatio_dev/textures/entity/gecko_bot_glowmask.png    emissive layer; its .mcmeta pulses the antenna bulb
 *   assets/animatio_dev/animatio/models/gecko_bot.geckolib.json   the descriptor that points Animatio at those files
 * </pre>
 * The clips keep GeckoLib's names ({@code animation.gecko_bot.idle}, ...). Idle always runs; walk fades in on top of it
 * while the mob moves; right-click plays wave, whose keys play a chime, emit hearts at the {@code antenna_tip}
 * locator, and send the instruction {@code "sparks 6"} (handled in {@link AnimatioDev}).
 */
public class GeckoBotEntity extends PathfinderMob {
    public static final AnimationRef IDLE = AnimationRef.of("animation.gecko_bot.idle");
    public static final AnimationRef WALK = AnimationRef.of("animation.gecko_bot.walk");
    public static final AnimationRef WAVE = AnimationRef.of("animation.gecko_bot.wave");

    private static final TransitionConfig FADE = TransitionConfig.of(0.2f);

    private boolean started;
    private boolean walking;

    public GeckoBotEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 12.0)
                .add(Attributes.MOVEMENT_SPEED, 0.22);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 1.0));
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 6f));
        goalSelector.addGoal(7, new RandomLookAroundGoal(this));
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide()) return;
        AnimationController controller = AnimatioApi.controller(this);
        if (!started) {
            started = true;
            controller.play(IDLE, PlayOptions.defaults().fadeIn(TransitionConfig.NONE));
        }
        boolean moving = getDeltaMovement().horizontalDistanceSqr() > 2.5e-4;
        if (moving != walking) {
            walking = moving;
            if (moving) controller.play(WALK, PlayOptions.defaults().priority(1).fadeIn(FADE));
            else controller.stop(WALK, FADE);
        }
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (level().isClientSide()) return InteractionResult.SUCCESS;
        AnimationController controller = AnimatioApi.controller(this);
        if (!controller.isPlaying(WAVE)) controller.play(WAVE, PlayOptions.defaults().priority(5).fadeIn(TransitionConfig.of(0.1f)));
        return InteractionResult.SUCCESS_SERVER;
    }
}
