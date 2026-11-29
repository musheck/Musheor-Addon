// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.mixin.meteor;

import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.combat.KillAura;
import meteordevelopment.meteorclient.utils.entity.SortPriority;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.Tameable;
import net.minecraft.entity.mob.*;
import net.minecraft.entity.passive.PassiveEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Set;

@Mixin(value = KillAura.class, remap = false)
public abstract class KillAuraMixin extends Module {

    @Shadow @Final private Setting<KillAura.ShieldMode> shieldMode;

    // ── Targeting ────────────────────────────────────────────────────────────────
    @Shadow @Final private Setting<Set<EntityType<?>>> entities;
    @Shadow @Final private Setting<Double> range;
    @Shadow @Final private Setting<Double> wallsRange;
    @Shadow @Final private Setting<Boolean> ignoreNamed;
    @Shadow @Final private Setting<Boolean> ignorePassive;
    @Shadow @Final private Setting<Boolean> ignoreTamed;

    public KillAuraMixin(Category category, String name, String description) {
        super(category, name, description);
    }

    /**
     * The age-filter settings are the one part of KillAura that is not stable across the Meteor
     * versions we build against, so they cannot be {@link Shadow}ed:
     * <ul>
     *   <li>1.21.4 / 1.21.5 / 1.21.8 — a single {@code mob-age-filter}</li>
     *   <li>1.21.11 — split into {@code passive-mob-age-filter} and {@code hostile-mob-age-filter}</li>
     * </ul>
     * Resolving them by setting name instead keeps this one source file compiling — and applying —
     * on all four. Falls back to {@code Both} (no filtering) if none of the names are present.
     */
    @Unique
    private KillAura.EntityAge ageFilter(String... names) {
        for (String name : names) {
            Setting<?> setting = settings.get(name);
            if (setting != null && setting.get() instanceof KillAura.EntityAge age) return age;
        }

        return KillAura.EntityAge.Both;
    }

    /** Age filter for passive mobs (animals, villagers). */
    @Unique
    private KillAura.EntityAge passiveAgeFilter() {
        return ageFilter("passive-mob-age-filter", "mob-age-filter");
    }

    /** Age filter for hostile mobs with baby variants (zombies, piglins, hoglins, zoglins). */
    @Unique
    private KillAura.EntityAge hostileAgeFilter() {
        return ageFilter("hostile-mob-age-filter", "mob-age-filter");
    }

    @Inject(method = "entityCheck", at = @At("HEAD"), cancellable = true)
    private void onEntityCheck(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (entity.equals(mc.player) || entity.equals(mc.getCameraEntity())) {
            cir.setReturnValue(false);
            return;
        }
        if ((entity instanceof LivingEntity livingEntity && livingEntity.isDead()) || !entity.isAlive()) {
            cir.setReturnValue(false);
            return;
        }

        Box hitbox = entity.getBoundingBox();
        if (!PlayerUtils.isWithin(
            MathHelper.clamp(mc.player.getX(), hitbox.minX, hitbox.maxX),
            MathHelper.clamp(mc.player.getY(), hitbox.minY, hitbox.maxY),
            MathHelper.clamp(mc.player.getZ(), hitbox.minZ, hitbox.maxZ),
            range.get()
        )) {
            cir.setReturnValue(false);
            return;
        }

        if (!entities.get().contains(entity.getType())) {
            cir.setReturnValue(false);
            return;
        }
        if (ignoreNamed.get() && entity.hasCustomName()) {
            cir.setReturnValue(false);
            return;
        }
        if (!PlayerUtils.canSeeEntity(entity) && !PlayerUtils.isWithin(entity, wallsRange.get())) {
            cir.setReturnValue(false);
            return;
        }
        if (ignoreTamed.get()
            && entity instanceof Tameable tameable
            && tameable.getOwner() != null
            && tameable.getOwner().equals(mc.player)
        ) {
            cir.setReturnValue(false);
            return;
        }
        if (ignorePassive.get()) {
            if (entity instanceof MobEntity mob && !mob.isAttacking() && !(mob instanceof MagmaCubeEntity)) {
                cir.setReturnValue(false);
                return;
            }
            if (entity instanceof HostileEntity hostile && !hostile.isAttacking()) {
                cir.setReturnValue(false);
                return;
            }
        }
        if (entity instanceof PlayerEntity player) {
            if (player.isCreative()) {
                cir.setReturnValue(false);
                return;
            }
            if (!Friends.get().shouldAttack(player)) {
                cir.setReturnValue(false);
                return;
            }
            if (shieldMode.get() == KillAura.ShieldMode.Ignore && player.isBlocking()) {
                cir.setReturnValue(false);
                return;
            }
        }
        if (entity instanceof PassiveEntity passive) {
            cir.setReturnValue(switch (passiveAgeFilter()) {
                case Baby -> passive.isBaby();
                case Adult -> !passive.isBaby();
                case Both -> true;
            });
            return;
        }
        cir.setReturnValue(true);
    }
}
