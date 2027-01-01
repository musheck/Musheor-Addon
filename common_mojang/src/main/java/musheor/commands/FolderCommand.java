// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.commands;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.arguments.StringArgumentType;
import meteordevelopment.meteorclient.commands.Command;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import java.awt.Desktop;
import java.io.File;
import java.io.IOException;

public class FolderCommand extends Command {

    public FolderCommand() {
        super("folder", "Opens a folder inside your .minecraft directory.");
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        // .folder — opens .minecraft root
        builder.executes(ctx -> {
            openFolder(mc.gameDirectory);
            return SINGLE_SUCCESS;
        });

        // .folder <subfolder> — opens a subfolder inside .minecraft
        builder.then(
            argument("folder", StringArgumentType.word())
                .suggests((ctx, suggestions) -> {
                    File mcDir = mc.gameDirectory;
                    File[] entries = mcDir.listFiles(File::isDirectory);
                    if (entries != null) {
                        for (File dir : entries) {
                            suggestions.suggest(dir.getName());
                        }
                    }
                    return suggestions.buildFuture();
                })
                .executes(ctx -> {
                    String folderName = StringArgumentType.getString(ctx, "folder");
                    File target = new File(mc.gameDirectory, folderName);

                    if (!target.exists() || !target.isDirectory()) {
                        error("Folder not found: " + folderName);
                        return SINGLE_SUCCESS;
                    }

                    openFolder(target);
                    return SINGLE_SUCCESS;
                })
        );
    }

    private void openFolder(File folder) {
        try {
            new ProcessBuilder("explorer.exe", folder.getAbsolutePath()).start();
        } catch (IOException e) {
            error("Failed to open folder: " + e.getMessage());
        }
    }
}
