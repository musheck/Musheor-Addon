// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.compat;

import xaero.map.gui.IRightClickableElement;
import xaero.map.gui.MapTileSelection;
import xaero.map.gui.dropdown.rightclick.RightClickOption;

import java.util.ArrayList;

public class XearoMapHooks {
    @FunctionalInterface
    public interface RightClickOptionsProvider {
        void addOptions(ArrayList<RightClickOption> options, IRightClickableElement element, MapTileSelection selection);
    }

    private static RightClickOptionsProvider provider = null;

    public static void setProvider(RightClickOptionsProvider p) {
        provider = p;
    }

    public static void apply(ArrayList<RightClickOption> options, IRightClickableElement element, MapTileSelection selection) {
        if (provider != null) provider.addOptions(options, element, selection);
    }
}
