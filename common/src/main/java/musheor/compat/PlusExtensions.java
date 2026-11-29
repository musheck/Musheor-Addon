// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.compat;

import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.Settings;
import meteordevelopment.meteorclient.systems.modules.Module;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Extension points that plus builds attach to modules living in src/main.
 *
 * A src/main module can't reference plus code — plus isn't compiled into public builds — and forking a
 * whole module per edition means maintaining two copies of logic that is 95% identical. Instead the
 * module declares one field:
 *
 * <pre>{@code private final PlusExtensions.Ext plus = PlusExtensions.attach(this, settings);}</pre>
 *
 * and calls through it at the few points where plus is allowed to contribute. In public builds every
 * lookup resolves to {@link #NONE}, whose methods are empty and return the neutral value, so behaviour
 * is identical to the hook not being there. The plus-only feature itself — its settings and its logic —
 * lives entirely in src/plus and never ships in a public jar.
 *
 * Extensions are additive and stack: several plus features can register against the same module and each
 * contributes independently, none of them replacing the module's own behaviour. They share a single
 * "Musheor+" settings group, filled in registration order.
 *
 * Registration happens from PlusInitializer, which musheor.onInitialize() runs before it constructs any
 * module, so extensions are always in place by the time a module's attach() looks for them.
 */
public final class PlusExtensions {
    public interface Ext {
        /** Called while the module is being constructed. Add plus-only settings to {@code group}. */
        default void onInit(Module module, SettingGroup group) {}

        default void onActivate(Module module) {}

        default void onDeactivate(Module module) {}

        /** Called from the module's tick, at the point it wants plus contributions applied. */
        default void onTick(Module module) {}

        /** True if the module should skip the automatic elytra/chestplate swap it would normally do. */
        default boolean suppressSwap(Module module) { return false; }
    }

    private static final Ext NONE = new Ext() {};
    private static final Map<Class<? extends Module>, List<Ext>> REGISTRY = new HashMap<>();

    private PlusExtensions() {}

    public static void register(Class<? extends Module> target, Ext ext) {
        REGISTRY.computeIfAbsent(target, k -> new ArrayList<>()).add(ext);
    }

    /**
     * Resolves the extensions for {@code module} and lets them add their settings.
     *
     * Call this from a field initialiser placed after the module's own settings, so the group created
     * here renders below them. With no extensions registered — every public build — nothing is created
     * and {@link #NONE} is returned, so the module shows no empty group.
     */
    public static Ext attach(Module module, Settings settings) {
        List<Ext> exts = REGISTRY.get(module.getClass());
        if (exts == null || exts.isEmpty()) return NONE;

        Ext ext = exts.size() == 1 ? exts.get(0) : new Composite(List.copyOf(exts));
        ext.onInit(module, settings.createGroup("Musheor+"));
        return ext;
    }

    /** Fans every call out to each registered extension, in registration order. */
    private record Composite(List<Ext> delegates) implements Ext {
        @Override
        public void onInit(Module module, SettingGroup group) {
            for (Ext ext : delegates) ext.onInit(module, group);
        }

        @Override
        public void onActivate(Module module) {
            for (Ext ext : delegates) ext.onActivate(module);
        }

        @Override
        public void onDeactivate(Module module) {
            for (Ext ext : delegates) ext.onDeactivate(module);
        }

        @Override
        public void onTick(Module module) {
            for (Ext ext : delegates) ext.onTick(module);
        }

        @Override
        public boolean suppressSwap(Module module) {
            for (Ext ext : delegates) if (ext.suppressSwap(module)) return true;
            return false;
        }
    }
}
