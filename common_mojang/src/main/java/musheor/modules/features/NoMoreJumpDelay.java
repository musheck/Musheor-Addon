// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.modules.features;

import meteordevelopment.meteorclient.systems.modules.Module;
import musheor.musheor;

public class NoMoreJumpDelay extends Module {
    public NoMoreJumpDelay() {
        super(
            musheor.MAIN, "no-jump-delay", "Removes the delay between jumps."
        );
    }
}
