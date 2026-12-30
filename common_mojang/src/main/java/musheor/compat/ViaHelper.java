// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.compat;

import java.lang.reflect.Method;

/** The version ViaFabricPlus translates our connection to, read by reflection so nothing breaks without it. */
public final class ViaHelper {
    private static final long REFRESH_MS = 500;

    private static boolean missing;
    private static Object v1_21;
    private static Method olderThan;
    private static boolean below1_21;
    private static long nextRefresh;

    private ViaHelper() {}

    /**
     * Whether the server sees us as a client older than 1.21, the version that turned enchantments like
     * Efficiency into attributes.
     */
    public static boolean isBelow1_21() {
        long now = System.currentTimeMillis();
        if (missing || now < nextRefresh) return below1_21;
        nextRefresh = now + REFRESH_MS;
        try {
            Object target = targetVersion();
            if (olderThan == null) {
                Class<?> version = Class.forName("com.viaversion.viaversion.api.protocol.version.ProtocolVersion");
                v1_21 = version.getField("v1_21").get(null);
                olderThan = version.getMethod("olderThan", version);
            }
            below1_21 = target != null && (boolean) olderThan.invoke(target, v1_21);
        } catch (ClassNotFoundException | NoSuchMethodException | NoSuchFieldException e) {
            missing = true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            below1_21 = false;
        }
        return below1_21;
    }

    private static Object targetVersion() throws ReflectiveOperationException {
        Class<?> main = Class.forName("com.viaversion.viafabricplus.ViaFabricPlus");
        try {
            return Class.forName("com.viaversion.viafabricplus.api.ViaFabricPlusBase").getMethod("getTargetVersion")
                .invoke(main.getMethod("getImpl").invoke(null));
        } catch (ClassNotFoundException | NoSuchMethodException e) {
            // Newer releases renamed both.
            return Class.forName("com.viaversion.viafabricplus.api.ViaFabricPlusAPI").getMethod("targetVersion")
                .invoke(main.getMethod("api").invoke(null));
        }
    }
}
