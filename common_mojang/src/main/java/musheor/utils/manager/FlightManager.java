// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.manager;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.world.TickRate;
import musheor.utils.system.MusheorSystem;
import musheor.utils.system.MusheorSystem.RocketMode;
import net.minecraft.ChatFormatting;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.network.syncher.EntityDataSerializer;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Fireworks;
import java.util.List;
import java.util.function.BooleanSupplier;

import static musheor.modules.automation.ElytraTweakz.elytraTweakz;
import static musheor.utils.Handlers.mc;
import static musheor.utils.internal.RateController.slotClicksLeft;
import static musheor.utils.manager.InventoryManager.*;

/**
 * Shared rocket-flight logic and state for the fly modules (KekFly and CreativeFly), which previously
 * carried identical copies of all of this. Tuning lives in MusheorSystem's Flight-Manager group
 * (rocket-mode, rocket-delay, launch-delay, rocket-timeout) so it is configured once globally.
 *
 * Only one fly module is ever meaningfully active at a time, so the tick state is held statically here.
 * It also publishes the active/flying flags the mixins read.
 *
 * Gliding has two strategies: the plain fall-flying handshake, and fake-fly (see {@link #bindFakeFly}).
 * Which one runs is decided by the active fly module's own {@code fake-fly} setting, which it binds here on
 * activate — both fly modules offer that setting and neither carries the mechanism.
 */
public class FlightManager {

    // — fake-fly ——————————————————————————————-
    //
    // Elytra flight while a chestplate stays equipped. Each "deploy" swaps an elytra on, sends
    // START_FALL_FLYING (and any queued rocket), and swaps the chestplate back — all inside one client tick,
    // so the server handles it as one batch. The server then clears the glide flag on its next entity tick,
    // because by then the chestplate is back on.
    //
    // Deploys are paced by the SERVER, not by a client tick count. A fixed cadence (this used to be "every 4
    // client ticks") only lines up with the server at exactly 20 TPS; as soon as the server runs even
    // slightly slow, client ticks start sharing server ticks and deploys drift against the server's clears,
    // which is what Grim flags. Instead we wait for the server's glide clear — the one packet that proves a
    // server tick has run on our last deploy — and only then deploy again, so the cycle follows the server
    // at whatever TPS it is actually running.
    //
    // Between the clear and the next deploy, the clear is kept off the client (it keeps gliding) and the
    // pongs behind it are held, so Grim keeps accepting gliding physics. The pongs go out immediately before
    // the next deploy's packets: Grim sees the clear applied, then a fresh START_FALL_FLYING with the elytra
    // on. Same mechanism KekBounce uses for its bounce fake-fly, see PongHold.
    //
    // It lives here rather than in the fly modules because gliding is what this class owns, and because
    // BOTH fly modules offer it — a copy in each would be the duplication this class exists to remove.
    // The modules contribute only their own setting, bound on activate.

    /** Chest armor slot id inside the player's own screen handler (5-8 = head, chest, legs, feet). */
    private static final int CHEST_ARMOR_SLOT = 6;

    /** The active fly module's fake-fly setting, and who bound it. Null when no fly module is running. */
    private static BooleanSupplier fakeFly;
    private static Module fakeFlyOwner;

    /** A module asked to fire while no elytra was on — fire it during the next elytra window. */
    private static boolean rocketRequested;

    /** Entity.FLAGS is the first tracked value every entity registers, so its id is always 0. */
    private static final int  FLAGS_ID    = 0;
    /** Bit 7 of Entity.FLAGS — the gliding flag. */
    private static final byte GLIDING_BIT = (byte) 0x80;

    /** Floor between deploys, so a low-ping connection does not spend a slot-click pair every tick. */
    private static final int MIN_DEPLOY_TICKS = 2;
    /** Longest we keep a clear held when we cannot deploy (click budget, screen open) before giving up. */
    private static final int MAX_HOLD_TICKS = 8;
    /** No world-time update for this long means the server is stalled — do not feed it deploys. */
    private static final float STALL_SECONDS = 1.5f;

    private static final Object holdLock = new Object();
    /** A deploy is out and we are waiting on the server's clear for it. */
    private static volatile boolean deployPending;
    /** The server's clear for the pending deploy arrived, i.e. it has ticked us on it. Set on the netty thread. */
    private static volatile boolean clearSeen;
    /** The clear is being kept off the client and PongHold is holding the pongs behind it. */
    private static volatile boolean glideClearHeld;
    private static int ticksSinceDeploy;
    private static int holdTicks;
    /**
     * Client ticks between the last two back-to-back deploys. A rocket requested in a chestplate only goes
     * out at the next deploy, so Persistent mode has to request that much earlier. Starts at the usual 4.
     */
    private static int deployIntervalTicks = 4;
    private static final int DEFAULT_DEPLOY_INTERVAL = 4;

    /**
     * Binds {@code module}'s fake-fly setting for as long as it is the active fly module, and puts the
     * player into the state fake-fly flies in.
     *
     * Call from onActivate BEFORE any auto-swap decision: {@link #fakeFlyEnabled()} is what tells a module
     * to leave its chestplate on.
     */
    public static void bindFakeFly(Module module, BooleanSupplier setting) {
        fakeFlyOwner = module;
        fakeFly = setting;
        rocketRequested = false;
        resetSync();
        if (fakeFlyEnabled()) stowWornElytra();
    }

    /**
     * Releases the binding. Call LAST in onDeactivate — the glide() a module may do on its way out still
     * has to run as fake-fly if that is what it was flying as.
     *
     * Keyed on the owner so a module shutting down after another already took over cannot unbind it.
     */
    public static void unbindFakeFly(Module module) {
        if (fakeFlyOwner != module) return;
        releaseGlideHold(true);
        fakeFlyOwner = null;
        fakeFly = null;
        rocketRequested = false;
        resetSync();
    }

    /** Whether the active fly module flies in a chestplate. Modules read this to skip their elytra swap. */
    public static boolean fakeFlyEnabled() {
        return fakeFly != null && fakeFly.getAsBoolean();
    }

    /**
     * Fake-fly's turn at keeping us gliding, called from {@link #glide()}.
     *
     * @return true when fake-fly owned the tick and glide() should do nothing further
     */
    private static boolean fakeFlyGlide() {
        if (!fakeFlyEnabled()) return false; // no fake-fly: fall through to the plain path

        // Gliding physics can only run in the air; takeoff is the module jumping off the ground.
        if (mc.player.onGround()) {
            pauseFakeFly();
            return true;
        }

        ticksSinceDeploy++;
        // We kept the clear off the client but have not managed to deploy since — let it through rather than
        // hold Grim's pongs indefinitely.
        if (glideClearHeld && ++holdTicks > MAX_HOLD_TICKS) releaseGlideHold(true);

        if (!deployDue() || slotClicksLeft() <= 4) return true;

        boolean wearingElytra = mc.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA);
        int elytraSlot = wearingElytra ? -1 : hotbarElytraSlot();
        if (!wearingElytra && (elytraSlot == -1 || mc.player.containerMenu != mc.player.inventoryMenu))
            return true;

        boolean swapped = false;

        // Confirm the server's last clear to Grim BEFORE the new deploy goes out, so it reads them in order:
        // glide cleared, then a fresh START_FALL_FLYING with the elytra on. The client is about to glide
        // again anyway, so it does not drop the glide in between.
        releaseGlideHold(false);
        // Only an unbroken cycle measures the cadence; the first deploy after a pause or a reset says nothing.
        if (deployPending) deployIntervalTicks = Math.min(ticksSinceDeploy, 20);
        clearSeen = false;
        deployPending = true;
        ticksSinceDeploy = 0;

        if (!wearingElytra) {
            // 1) swap the elytra onto the chest armor slot; the chestplate lands in the hotbar slot it came from.
            swapChestArmor(elytraSlot);
            swapped = true;
        }

        // 2) resend the fall-fly packet, and if a module queued a rocket, fire it now while the elytra is
        //    briefly equipped. We only fire on request — never on our own initiative — so the module's
        //    timing (delay, velocity threshold, etc.) is fully respected.
        startFallFlying();
        if (rocketRequested) {
            rocketRequested = false;
            // fireRocket guards its own lookup, but check here too so a swapped-back chestplate never eats
            // the request silently.
            if (getSlotWithItem(Items.FIREWORK_ROCKET) != -1) {
                fireRocket(); // elytra is on right now, so this boosts rather than throwing a dud
            }
        }

        if (swapped) {
            // 3) the same click again puts the chestplate back on and the elytra back in its hotbar slot.
            swapChestArmor(elytraSlot);
        }

        return true;
    }

    /**
     * Whether fake-fly should deploy this tick.
     *
     * Normally that is "the server has ticked our last deploy" ({@link #clearSeen}). The timeout covers a
     * deploy the server never clears — it refused the glide, or the swap back was refused so we are still
     * in the elytra — and scales with ping and the measured TPS, so a slow server is never mistaken for a
     * lost clear and deployed into a second time.
     */
    private static boolean deployDue() {
        if (ticksSinceDeploy < MIN_DEPLOY_TICKS) return false;
        if (TickRate.INSTANCE.getTimeSinceLastTick() > STALL_SECONDS) return false;
        if (!deployPending || clearSeen) return true;
        return ticksSinceDeploy > clearTimeoutTicks();
    }

    /** Client ticks a clear can reasonably take to come back: a round trip plus two server ticks. */
    private static int clearTimeoutTicks() {
        return MIN_DEPLOY_TICKS + (int) Math.ceil((ping() + 2 * 1000.0 / tps()) / 50.0);
    }

    /** Measured server TPS, 20 until there is a measurement. */
    public static float tps() {
        float tps = TickRate.INSTANCE.getTickRate();
        return tps <= 0 ? 20 : Math.min(tps, 20);
    }

    /** Our round-trip latency in ms, as the server reports it in the tab list. */
    public static int ping() {
        if (mc.getConnection() == null || mc.player == null) return 0;
        PlayerInfo entry = mc.getConnection().getPlayerInfo(mc.player.getUUID());
        return entry != null ? entry.getLatency() : 0;
    }

    /**
     * Fake-fly's view of incoming packets. The fly modules forward their PacketEvent.Receive here; it runs on
     * the netty thread.
     *
     * Watches for the server clearing our glide flag after a deploy: that marks the server tick, which is
     * what {@link #deployDue()} waits on. The clear is kept off the client and the pongs behind it are held
     * until the next deploy, so Grim keeps accepting the glide in between.
     */
    public static void onPacketReceive(PacketEvent.Receive event) {
        if (!fakeFlyEnabled()) return;

        // A setback has to be answered straight away. Send the held pongs now (before the teleport is
        // applied) and start the cycle over on the main thread.
        if (event.packet instanceof ClientboundPlayerPositionPacket) {
            if (glideClearHeld || PongHold.isActive()) {
                PongHold.release();
                mc.execute(() -> {
                    releaseGlideHold(true);
                    deployPending = false;
                });
            }
            return;
        }

        if (!(event.packet instanceof ClientboundSetEntityDataPacket packet) || !deployPending) return;
        LocalPlayer player = mc.player;
        if (player == null || packet.id() != player.getId()) return;

        List<SynchedEntityData.DataValue<?>> values = packet.packedItems();
        for (int i = 0; i < values.size(); i++) {
            SynchedEntityData.DataValue<?> entry = values.get(i);
            if (entry.id() != FLAGS_ID || !(entry.value() instanceof Byte flags)) continue;
            if ((flags & GLIDING_BIT) != 0) return;

            clearSeen = true;
            if (!player.isFallFlying()) return;

            @SuppressWarnings("unchecked")
            EntityDataSerializer<Byte> handler = (EntityDataSerializer<Byte>) entry.serializer();
            synchronized (holdLock) {
                try {
                    values.set(i, new SynchedEntityData.DataValue<>(entry.id(), handler, (byte) (flags | GLIDING_BIT)));
                } catch (UnsupportedOperationException e) {
                    return; // an unencoded (singleplayer) packet can carry an immutable list — let the clear through
                }
                holdTicks = 0;
                glideClearHeld = true;
                PongHold.begin();
            }
            return;
        }
    }

    /**
     * Ends the current fake-fly cycle: sends any held pongs and lets the clear through on the client. The next
     * glide() starts a fresh cycle.
     *
     * Only glide() ever releases a hold on its own, so a module that skips glide() for a tick (paused, on the
     * ground, in a queue) must call this, or Grim's pongs stay held for as long as it is skipping.
     */
    public static void pauseFakeFly() {
        releaseGlideHold(true);
        deployPending = false;
    }

    /** Fly modules forward GameLeftEvent here: held pongs belong to a connection that is gone. */
    public static void onGameLeft() {
        PongHold.reset();
        resetSync();
    }

    /**
     * Sends the held pongs and stops holding.
     *
     * @param dropClientGlide also let the clear through on the client — false only when a deploy follows
     *                        immediately and the client is about to glide again anyway
     */
    private static void releaseGlideHold(boolean dropClientGlide) {
        boolean held;
        synchronized (holdLock) {
            held = glideClearHeld;
            glideClearHeld = false;
            holdTicks = 0;
            PongHold.release();
        }
        if (held && dropClientGlide && mc.player != null && mc.player.isFallFlying()) mc.player.stopFallFlying();
    }

    private static void resetSync() {
        synchronized (holdLock) {
            glideClearHeld = false;
            holdTicks = 0;
        }
        deployPending = false;
        clearSeen = false;
        ticksSinceDeploy = MIN_DEPLOY_TICKS; // first deploy goes out on the first airborne tick
        deployIntervalTicks = DEFAULT_DEPLOY_INTERVAL;
    }

    /**
     * Swaps {@code hotbarSlot} with the chest armor slot using a vanilla SWAP click on the player's own
     * inventory — exactly what pressing a number key while hovering the armor slot does.
     *
     * The hotbar slot travels as the click's button argument, so nothing needs to be *selected* first.
     * This used to read {@code selectedSlot} instead, which forced the caller to bracket every swap with a
     * pair of selectHotbarSlot calls: two extra UpdateSelectedSlot packets and a visibly flickering held
     * item, four times a second, for no gain.
     *
     * Called twice per cycle — it is the same physical swap both ways (elytra on, then chestplate back),
     * so the same slot is passed each time.
     *
     */
    private static void swapChestArmor(int hotbarSlot) {
        mc.gameMode.handleContainerInput(
            mc.player.inventoryMenu.containerId,
            CHEST_ARMOR_SLOT,
            hotbarSlot,
            ContainerInput.SWAP,
            mc.player
        );
    }

    /**
     * Fake-fly flies in a chestplate and re-equips an elytra from the HOTBAR for a tick at a time, so an
     * elytra that is already worn when we activate is wrong twice over: it is the wrong thing to be
     * wearing, and it is not where {@link #fakeFlyGlide()} looks for it. Get it into the hotbar and put a
     * chestplate on in its place.
     *
     * A chestplate already in the hotbar does both halves in a single SWAP. Otherwise the elytra goes to an
     * empty hotbar slot — leaving the chest bare, which is the "just take it off" case — and a chestplate
     * from anywhere in the inventory is moved in behind it.
     *
     * Idempotent: a player who is not wearing an elytra is already in the state this wants, so callers can
     * use it as a plain "get back into the chestplate" — which is what KekBounce does when it comes out of
     * its eat fallback.
     */
    public static void stowWornElytra() {
        if (mc.player == null || mc.gameMode == null) return;
        if (!mc.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) return;
        // CHEST_ARMOR_SLOT is only slot 6 on our own inventory handler.
        if (mc.player.containerMenu != mc.player.inventoryMenu) return;

        int chestplate = getSlotWithChestplate();

        // Hotbar chestplate: one click equips it and parks the elytra in the slot it vacated.
        if (chestplate >= 0 && chestplate <= 8) {
            swapChestArmor(chestplate);
            return;
        }

        int free = emptyHotbarSlot();
        if (free == -1) {
            // Bail rather than swapping into an occupied slot: that would push a non-armor item at the chest
            // slot, the server would reject the whole click, and we would carry on thinking the elytra was
            // stowed.
            MusheorSystem.debug("%sFake-fly: no free hotbar slot to stow the equipped elytra.", ChatFormatting.RED);
            return;
        }

        swapChestArmor(free);
        if (chestplate != -1) InvUtils.move().from(chestplate).toArmor(2);
    }

    /** A hotbar slot (0-8) holding a non-broken elytra, or -1 if none is in the hotbar. */
    public static int hotbarElytraSlot() {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (stack.is(Items.ELYTRA) && stack.getMaxDamage() - stack.getDamageValue() > 1) return i;
        }
        return -1;
    }

    /**
     * A genuinely empty hotbar slot, or -1. Deliberately not InventoryManager's findEmptyHotbarSlot, which
     * falls back to a random OCCUPIED slot when the hotbar is full — harmless where it parks a spare item,
     * but here it would silently clobber whatever was in that slot.
     */
    private static int emptyHotbarSlot() {
        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getItem(i).isEmpty()) return i;
        }
        return -1;
    }

    private static int ticksPassed;
    private static int pendingTicks;
    private static long timeSinceLastRocket;

    // Our newest live firework, as last seen by trackRockets(). serverTicks is how long the SERVER has been
    // ticking it — see trackRockets for why that is not just its client age.
    private static int trackedRocketId = -1;
    private static int trackedRocketAge;
    private static double trackedRocketServerTicks;
    private static int trackedRocketMinLife;
    /** A rocket went out and its entity has not shown up yet; Persistent must not fire into that gap. */
    private static boolean awaitingRocket;
    private static int ticksSinceFire;
    private static int lastTrackedPlayerAge = Integer.MIN_VALUE;

    private static boolean active; // a fly module is enabled
    private static boolean flying; // ...and past its launch delay

    // ── lifecycle ────────────────────────────────────────────────────────────

    /** Call from a fly module's onActivate. */
    public static void reset() {
        ticksPassed = -1;
        pendingTicks = 0;
        timeSinceLastRocket = 0;
        trackedRocketId = -1;
        awaitingRocket = false;
        active = true;
        flying = false;
    }

    /**
     * True when there is no usable elytra available at all — the fly modules refuse to activate on it.
     *
     * The worn check is not redundant. {@link InventoryManager#getSlotWithElytra()} walks
     * {@code inventory.main}, which is the 36 hotbar + main slots only; armor is not part of it. So an
     * elytra we already have on is invisible to it, and asking the inventory alone reported "no elytra
     * found" for the single most common way to start a flight — already wearing the thing.
     *
     * Both paths hold the elytra to the same durability bar, so a worn-out elytra is still invalid.
     */
    public static boolean invalid() {
        if (mc.player == null) return true;

        ItemStack worn = mc.player.getItemBySlot(EquipmentSlot.CHEST);
        if (worn.is(Items.ELYTRA)
            && worn.getMaxDamage() - worn.getDamageValue() > elytraTweakz.durabilityThreshold.get()) return false;

        return getSlotWithElytra() == -1;
    }

    /** Call from a fly module's onDeactivate. */
    public static void stop() {
        active = false;
        flying = false;
    }

    /**
     * Force the server's sneak state to match ours, bypassing vanilla's change-detection.
     *
     * The client only sends PRESS/RELEASE_SHIFT_KEY when isSneaking() flips, and it records what it
     * "last told" the server in lastSneaking. If the server latches sneaking for some other reason (a
     * setback, a duplicated packet, an anti-cheat reading our rotation/fake-fly packets oddly), the client
     * still thinks it already reported the truth, so no correction is ever sent — leaving us server-side
     * sneaking while the client isn't. That desync rubberbands us and turns right-clicks into block-places
     * (so containers won't open). The server never reports our own sneak back, so we can't "read" it — we
     * just assert the truth. A redundant RELEASE_SHIFT is a harmless no-op server-side.
     */

    public static boolean isActive() { return active; }

    /**
     * True only while a fly module owns the flight state AND we are (or are being kept) gliding.
     *
     * The {@code active} half is load-bearing, not belt-and-braces. {@code flying} is deliberately
     * latched rather than mirrored from {@code isGliding()} —
     * fake-fly spends most ticks wearing a chestplate, where the client is not gliding, and the pose
     * mixins still need the flag held high across those ticks. But {@link #tick()} is also driven by
     * ElytraTweakz, which never calls {@link #reset()} or {@link #stop()}, so a single genuine elytra
     * glide there used to latch this true permanently — pinning {@code MixinEntity.getPose()} to
     * GLIDING and crawling the player any time an elytra was worn, with every module switched off.
     * Gating on the owning module means the latch can only ever be read while someone owns it.
     */
    public static boolean isFlying() { return flying && active; }
    public static void setFlying()   { flying = true; }

    /** Ticks since the active fly module was enabled. */
    public static int ticks() { return ticksPassed; }

    /** True once the launch delay has elapsed — i.e. flight logic should be applying. */
    public static boolean started() {
        return ticksPassed > MusheorSystem.Manager.launchDelay.get();
    }

    /**
     * Advances the shared tick state. Returns false while still inside the launch delay, in which case the
     * caller should skip its flight logic for this tick.
     */
    public static void tick() {
        // Before the launch-delay return: a rocket keeps ageing on the server whether we fly yet or not.
        trackRockets();
        ticksPassed++;
        if (ticksPassed < MusheorSystem.Manager.launchDelay.get()) return;

        // On the glide -> ground transition (landing), re-assert our sneak state. This is the moment the
        // "server thinks I'm sneaking" latch bites — you land, try to open a container, and it places a
        // block instead. Asserting the truth here clears it without waiting for a module toggle.
        if (mc.player != null) {
            boolean gliding = mc.player.isFallFlying();
            if (gliding) flying = true;
            // Keep the latch honest when nobody owns it. ElytraTweakz drives tick() too (it needs the
            // rocket cooldown below), and without this the flag it raises here would survive both the
            // landing and the module being switched off.
            else if (!active) flying = false;
        }

        // Tick down the post-fire cooldown. Firing itself is driven by the modules' tryRocket() calls;
        // this just lets the guard in tryRocket() lapse once enough ticks have passed.
        if (pendingTicks > 0) pendingTicks--;
    }

    // ── rockets ──────────────────────────────────────────────────────────────

    /** True while a rocket is still boosting us — a live firework, or within the Custom delay window. */
    public static boolean hasRocket() {
        if (MusheorSystem.Manager.rocketMode.get() == RocketMode.Custom) {
            return System.currentTimeMillis() - timeSinceLastRocket
                < MusheorSystem.Manager.rocketDelay.get() * 1000;
        }
        trackRockets();
        return trackedRocketId != -1;
    }

    /** Whether the configured rocket mode wants a new rocket right now. */
    private static boolean rocketDue() {
        if (MusheorSystem.Manager.rocketMode.get() != RocketMode.Persistent) return !hasRocket();
        trackRockets();

        // One in flight already: wait for it to show up instead of firing a second into the round trip,
        // unless it is so overdue that the server evidently refused it.
        if (awaitingRocket) {
            if (ticksSinceFire <= spawnTimeoutTicks()) return false;
            awaitingRocket = false;
        }
        if (trackedRocketId == -1) return true;
        return trackedRocketServerTicks >= trackedRocketMinLife - persistentLeadTicks();
    }

    /**
     * Follows our newest firework and how many SERVER ticks it has lived.
     *
     * A firework's lifetime is counted in server ticks (see {@link #minLifetime}), but the client runs a
     * fixed 20 ticks a second regardless. At 10 TPS the server ages a rocket half as fast as our client ticks
     * pass, so counting client ticks would refresh it twice as often as needed. Each client tick therefore
     * contributes {@code tps / 20} server ticks — at the TPS measured when that tick happened, so a server
     * that slows mid-flight is followed tick by tick — and nothing at all while the server is stalled,
     * because a server that is not ticking is not ageing the rocket either.
     *
     * Driven by the entity's own client age rather than by how often we are called: the client world ticks
     * the entity even on ticks a fly module skips, and those count too. Runs at most once per client tick.
     */
    private static void trackRockets() {
        if (mc.player == null || mc.level == null) return;
        if (mc.player.tickCount == lastTrackedPlayerAge) return;
        lastTrackedPlayerAge = mc.player.tickCount;
        if (awaitingRocket) ticksSinceFire++;

        FireworkRocketEntity newest = null;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity instanceof FireworkRocketEntity rocket && rocket.getOwner() == mc.player
                && (newest == null || rocket.tickCount < newest.tickCount)) newest = rocket;
        }

        if (newest == null) {
            trackedRocketId = -1;
            return;
        }

        double serverPerClient = serverTicksPerClientTick();
        if (newest.getId() != trackedRocketId) {
            trackedRocketId = newest.getId();
            trackedRocketAge = newest.tickCount;
            trackedRocketServerTicks = newest.tickCount * serverPerClient;
            trackedRocketMinLife = minLifetime(newest.getItem());
            // Only a rocket young enough to be the one we fired ends the wait; an older one taking over
            // because a newer one died is not it.
            if (newest.tickCount <= ticksSinceFire) awaitingRocket = false;
            return;
        }
        trackedRocketServerTicks += (newest.tickCount - trackedRocketAge) * serverPerClient;
        trackedRocketAge = newest.tickCount;
    }

    /** Server ticks that pass per client tick right now: TPS / 20, and 0 while the server is stalled. */
    private static double serverTicksPerClientTick() {
        if (TickRate.INSTANCE.getTimeSinceLastTick() > STALL_SECONDS) return 0;
        return tps() / 20.0;
    }

    /**
     * The shortest a firework of this stack can live, in server ticks.
     *
     * Vanilla rolls {@code 10 * (1 + flight) + rand(0..5) + rand(0..6)}: a flight-3 rocket lives 40–51 ticks,
     * about 45 on average. Persistent refreshes against the 40, not the average — the one guarantee there
     * is that the current rocket is still alive at that point.
     */
    private static int minLifetime(ItemStack stack) {
        Fireworks fireworks = stack.get(DataComponents.FIREWORKS);
        return 10 * (1 + (fireworks != null ? fireworks.flightDuration() : 0));
    }

    /**
     * How many server ticks before the current rocket's minimum lifetime the next one must be fired, so the
     * new rocket is already boosting on our client when the old one can first disappear.
     *
     * Measured from when our client first saw the old rocket, the new one shows up on our client a full round
     * trip after we fire it, plus the wait for the server's next tick to process the packet. The old one's
     * removal reaches us one-way late too, but so did its spawn, so that cancels. On top: one client tick
     * because we only check once per tick, one server tick of margin, and — flying in a chestplate — the wait
     * for the next fake-fly deploy, since that is the only moment a requested rocket can actually go out.
     * The real-time parts are converted at the current TPS: a slow server needs fewer server ticks of lead
     * for the same ping.
     */
    private static double persistentLeadTicks() {
        double ms = ping() + 50;
        if (fakeFlyEnabled()) ms += deployIntervalTicks * 50;
        return ms * tps() / 1000.0 + 2; // + the processing tick and the margin tick
    }

    /** Client ticks to wait for a fired rocket to appear before deciding the server never spawned it. */
    private static int spawnTimeoutTicks() {
        int roundTrip = (int) Math.ceil((ping() + 2 * 1000.0 / tps()) / 50.0) + 2;
        return Math.max(MusheorSystem.Manager.rocketTimeout.get(), roundTrip);
    }

    /**
     * A module asking to fire a rocket now. This is the single entry point modules should call whenever
     * their own logic decides a rocket is due (respecting whatever delay/threshold they impose).
     *
     * If an elytra is equipped it fires immediately. If one isn't, firing would just throw a firework
     * into the chestplate, so the request is deferred into fake-fly's next elytra window instead. With
     * fake-fly off the request is dropped. Either way the module owns the timing; glide() never fires on
     * its own initiative.
     */
    public static void tryRocket() {
        // Never light one while something else owns our rotation (a placement that needs us facing a
        // particular way). fireRocket() aims the interact packet with RotationManager's rotation, so the
        // boost would go along the BLOCK's facing rather than the flight's — straight up or down whenever
        // the block wants a ±90 pitch. A firework in the wrong direction does not bend a flight, it ends
        // it. The request is dropped rather than deferred: the rotation is borrowed for a tick or two, and
        // the next call fires normally once it comes back.
        if (RotationManager.outranksMovement()) return;

        // pendingTicks is the post-fire cooldown: a freshly-fired rocket takes a tick or two to spawn
        // client-side, so hasRocket() reads false in the meantime. Without this guard the several
        // tryRocket() calls per tick would each fire again before the entity registers — a double rocket.
        // Guarding the REQUEST here means the fake-fly path respects the delay too.
        if (pendingTicks > 0 || !rocketDue()) return;
        if (getSlotWithItem(Items.FIREWORK_ROCKET) == -1) return;

        if (!mc.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
            if (fakeFlyEnabled()) rocketRequested = true;
            return;
        }
        fireRocket();
    }

    /** Actually sends the firework-use packet. Callers own the "should we fire" decision. */
    public static void fireRocket() {
        // Guarded here as well as in tryRocket, because a deferred fake-fly request fires
        // through this method directly — and a rocket queued while we were steering must still not go out
        // in a rotation a placement borrowed in the meantime. See tryRocket for why that is fatal.
        if (RotationManager.outranksMovement()) return;

        int rocket = getSlotWithItem(Items.FIREWORK_ROCKET);
        if (rocket == -1) return;
        // Fire in the SERVER rotation, not the camera. The server applies the interact packet's yaw/pitch
        // to our look, so a firework used at camera rotation while the server thinks we face serverYaw
        // boosts us off-prediction for that tick — desyncing us a little with every rocket, which is what
        // makes rocket-flight rubberband worse and worse over time. yawOr/pitchOr fall back to the real
        // look when no server rotation is active (e.g. Slide mode).
        float yaw = RotationManager.yawOr(mc.player.getYRot());
        float pitch = RotationManager.pitchOr(mc.player.getXRot());
        silentSwap(rocket, () -> mc.gameMode.startPrediction(
            mc.level, sequence -> new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, sequence, yaw, pitch)
        ));
        MusheorSystem.debug("%sAttempted to fire a rocket!", ChatFormatting.AQUA);
        pendingTicks = MusheorSystem.Manager.rocketTimeout.get();
        timeSinceLastRocket = System.currentTimeMillis();
        awaitingRocket = true;
        ticksSinceFire = 0;
    }

    /**
     * Keeps us in the fall-flying state. Fake-fly gets first refusal and may take the tick over entirely;
     * otherwise we just (re)assert fall-flying while airborne.
     */
    public static void glide() {
        if (mc.player == null || mc.getConnection() == null || mc.gameMode == null) return;
        if (mc.player.isUnderWater()) return;

        if (fakeFlyGlide()) return;

        if (!mc.player.isFallFlying() && !mc.player.onGround()) {
            startFallFlying();
            setFlying();
        }
    }

    /**
     * Sends the start-fall-flying command and mirrors it client-side. Shared by the plain glide path and
     * by fake-fly's elytra window, so both use the exact same handshake.
     */
    public static void startFallFlying() {
        mc.gameMode.startPrediction(mc.level, (sequence) ->
            new ServerboundPlayerCommandPacket(mc.player, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
        mc.player.startFallFlying();
        setFlying();
    }
}
