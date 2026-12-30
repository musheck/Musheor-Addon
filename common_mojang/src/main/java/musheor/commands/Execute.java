// SPDX-License-Identifier: GPL-3.0-or-later

package musheor.commands;

import meteordevelopment.meteorclient.commands.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.suggestion.Suggestions;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;

public class Execute extends Command {
    private static final Map<String, Class<?>> CLASS_CACHE = new HashMap<>();
    private static final Map<String, List<String>> METHOD_CACHE = new HashMap<>();
    private static final String BASE_PACKAGE = "musheor";

    public Execute() {
        super("execute", "Run test methods dynamically and auto-suggest available ones.");
        loadClasses(BASE_PACKAGE);
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder
            .then(argument("call", StringArgumentType.greedyString())
                .suggests(this::suggestMethods)
                .executes(this::execute));
    }

    private int execute(CommandContext<ClientSuggestionProvider> context) {
        String input = StringArgumentType.getString(context, "call");

        try {
            String[] tokens = input.split(" ");
            if (tokens.length == 0) {
                error("Usage: .execute ClassName.methodName [args...]");
                return SINGLE_SUCCESS;
            }

            String[] parts = tokens[0].split("\\.");
            if (parts.length != 2) {
                error("Use format: ClassName.methodName");
                return SINGLE_SUCCESS;
            }

            String className = parts[0];
            String methodName = parts[1];

            Class<?> cls = CLASS_CACHE.get(className);
            if (cls == null) {
                error("Unknown class: " + className);
                return SINGLE_SUCCESS;
            }

            String[] args = Arrays.copyOfRange(tokens, 1, tokens.length);

            Method target = findMatchingMethod(cls, methodName, args.length);
            if (target == null) {
                error("No suitable method found for " + methodName + " with " + args.length + " args.");
                return SINGLE_SUCCESS;
            }

            Object[] converted = convertArgs(target.getParameterTypes(), args);
            Object instance = Modifier.isStatic(target.getModifiers()) ? null : cls.getDeclaredConstructor().newInstance();

            target.setAccessible(true);
            Object result = target.invoke(instance, converted);

            info("Executed " + tokens[0] + (result != null ? " -> " + result : ""));
        } catch (Exception e) {
            error("Error: " + e.getClass().getSimpleName() + " - " + e.getMessage());
            e.printStackTrace();
        }

        return SINGLE_SUCCESS;
    }

    private Method findMatchingMethod(Class<?> cls, String name, int argCount) {
        for (Method m : cls.getDeclaredMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == argCount)
                return m;
        }
        return null;
    }

    private Object[] convertArgs(Class<?>[] types, String[] args) {
        Object[] converted = new Object[args.length];
        for (int i = 0; i < args.length; i++) {
            converted[i] = convertArg(args[i], types[i]);
        }
        return converted;
    }

    private Object convertArg(String s, Class<?> type) {
        try {
            if (type == String.class) return s;
            if (type == int.class || type == Integer.class) return Integer.parseInt(s);
            if (type == double.class || type == Double.class) return Double.parseDouble(s);
            if (type == float.class || type == Float.class) return Float.parseFloat(s);
            if (type == boolean.class || type == Boolean.class) return Boolean.parseBoolean(s);
            if (type == long.class || type == Long.class) return Long.parseLong(s);

            if (type == net.minecraft.resources.Identifier.class)
                return net.minecraft.resources.Identifier.parse(s);

            if (type == net.minecraft.world.item.Item.class)
                return net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.parse(s));

            if (type == net.minecraft.world.item.ItemStack.class) {
                String[] parts = s.split(":");
                net.minecraft.world.item.Item item;
                int count = 1;
                if (parts.length >= 2 && parts[0].equalsIgnoreCase("minecraft")) {
                    item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.fromNamespaceAndPath(parts[0], parts[1]));
                    if (parts.length == 3) {
                        try { count = Integer.parseInt(parts[2]); } catch (Exception ignored) {}
                    }
                } else if (parts.length == 1) {
                    item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.fromNamespaceAndPath("minecraft", parts[0]));
                } else {
                    item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.parse(s));
                }
                if (item == null) return null;
                return new net.minecraft.world.item.ItemStack(item, count);
            }

            if (type == net.minecraft.world.entity.player.Player.class) {
                var mc = meteordevelopment.meteorclient.MeteorClient.mc;
                if (s.equalsIgnoreCase("@p") || s.equalsIgnoreCase("self")) return mc.player;
            }

            return s;
        } catch (Exception e) {
            System.err.println("[Execute] Failed to convert '" + s + "' to " + type.getSimpleName() + ": " + e);
            return null;
        }
    }

    private CompletableFuture<Suggestions> suggestMethods(CommandContext<ClientSuggestionProvider> context, SuggestionsBuilder builder) {
        String input = builder.getRemaining();

        if (!input.contains(".")) {
            CLASS_CACHE.keySet().stream()
                .filter(name -> name.startsWith(input))
                .forEach(builder::suggest);
        } else {
            String className = input.substring(0, input.indexOf('.'));
            List<String> methods = METHOD_CACHE.get(className);
            if (methods != null) {
                String prefix = className + ".";
                methods.stream()
                    .map(m -> prefix + m)
                    .filter(name -> name.startsWith(input))
                    .forEach(builder::suggest);
            }
        }

        return builder.buildFuture();
    }

    private void loadClasses(String basePackage) {
        // FabricLoader.getModContainer works in both dev (class output dir) and prod (zip filesystem).
        // The old getContextClassLoader().getResources() approach fails in Loom's dev env because
        // KnotClassLoader doesn't expose mod-class directories through the context classloader.
        var container = FabricLoader.getInstance().getModContainer("musheor").orElse(null);
        if (container == null) {
            System.err.println("[Execute] Could not find musheor mod container.");
            return;
        }

        String pkgPath = basePackage.replace('.', '/');

        for (Path root : container.getRootPaths()) {
            Path pkgDir = root.resolve(pkgPath);
            if (!Files.exists(pkgDir)) continue;
            try (var stream = Files.walk(pkgDir)) {
                stream.filter(p -> p.getFileName().toString().endsWith(".class"))
                    .forEach(p -> {
                        String rel = root.relativize(p).toString()
                            .replace('/', '.').replace('\\', '.').replace(".class", "");
                        registerClass(rel);
                    });
            } catch (Exception e) {
                System.err.println("[Execute] Scan failed on " + root + ": " + e);
            }
        }
    }

    private void registerClass(String fullName) {
        try {
            Class<?> cls = Class.forName(fullName);
            String simple = cls.getSimpleName();
            CLASS_CACHE.put(simple, cls);

            List<String> names = new ArrayList<>();
            for (Method m : cls.getDeclaredMethods()) {
                if (!m.isSynthetic()) names.add(m.getName());
            }
            METHOD_CACHE.put(simple, names);
        } catch (Throwable ignored) {}
    }
}
