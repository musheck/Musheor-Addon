// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.features;

import meteordevelopment.meteorclient.systems.modules.Module;
import musheor.musheor;

public class CoordHider extends Module {

    public CoordHider() {
        super(musheor.MAIN, "coord-hider", "Hides the coordinates in the F3 debug screen, meteor hud and Xaero's minimap / world map.");
    }
}
