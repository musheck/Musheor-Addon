// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.utils.manager;

import net.minecraft.network.packet.c2s.common.CommonPongC2SPacket;

import java.util.ArrayDeque;

import static musheor.utils.Handlers.mc;

/**
 * Defers our replies to the server's ping (transaction) packets for a few ticks.
 *
 * Grim brackets every state change it sends us — including the glide flag being cleared — between two
 * pings, and treats the change as applied on our side once the pong for the second one comes back. Until
 * then it has to accept physics for either state. KekBounce's fake-fly keeps gliding on the client after the
 * server has cleared the flag, so while it does that the pongs are held back and then released, in order,
 * the moment the client really drops the glide. See KekBounce#tickFakeFly.
 *
 * Synchronized: pongs are held on the main thread, but a setback releases them from the netty thread.
 */
public class PongHold {
    private static final ArrayDeque<Integer> held = new ArrayDeque<>();
    private static volatile boolean active;

    /** Starts holding. Safe to call from the netty thread, which is where the glide clear is spotted. */
    public static synchronized void begin() {
        active = true;
    }

    public static synchronized boolean isActive() {
        return active;
    }

    /** @return true when the pong was queued and must not be sent now */
    public static synchronized boolean hold(int parameter) {
        if (!active) return false;
        held.addLast(parameter);
        return true;
    }

    /** Stops holding and sends everything queued, oldest first. */
    public static synchronized void release() {
        active = false;
        if (held.isEmpty()) return;
        if (mc.getNetworkHandler() == null) {
            held.clear();
            return;
        }
        while (!held.isEmpty()) mc.getNetworkHandler().sendPacket(new CommonPongC2SPacket(held.pollFirst()));
    }

    /** Drops the queue without sending it — only for a dead connection. */
    public static synchronized void reset() {
        active = false;
        held.clear();
    }
}
