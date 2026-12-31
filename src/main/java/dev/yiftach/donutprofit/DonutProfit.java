package dev.yiftach.donutprofit;

import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.OptionalDouble;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

public class DonutProfit implements ClientModInitializer {
    private double profit;
    private long lastOnline;
    private String lastText = "";
    private boolean lastOverlay;
    private long lastTime;
    private final ArrayDeque<String> moneyLines = new ArrayDeque<>();

    @Override
    public void onInitializeClient() {
        // New session on join. A quick reconnect or server switch (under 60s) keeps the total.
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            if (System.currentTimeMillis() - lastOnline > 60_000) profit = 0;
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (onDonut()) lastOnline = System.currentTimeMillis();
        });
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> onMessage(message.getString(), overlay));

        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("donutprofit", "profit"), (graphics, delta) -> {
            if (!onDonut()) return;
            Minecraft mc = Minecraft.getInstance();
            String sign = profit > 0 ? "+" : profit < 0 ? "-" : "";
            String line = "Profit: " + sign + "$" + String.format(Locale.US, "%,.0f", Math.abs(profit));
            int color = profit > 0 ? 0xFF55FF55 : profit < 0 ? 0xFFFF5555 : 0xFFFFFFFF;
            graphics.text(mc.font, line, graphics.guiWidth() - mc.font.width(line) - 6, 6, color);
        });

        // /profit reset | add <amount> | remove <amount> | log
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
            ClientCommands.literal("profit")
                .then(ClientCommands.literal("reset").executes(c -> { profit = 0; return 1; }))
                .then(ClientCommands.literal("log").executes(c -> {
                    moneyLines.forEach(l -> c.getSource().sendFeedback(Component.literal(l)));
                    return 1;
                }))
                .then(ClientCommands.literal("add").then(ClientCommands.argument("amount", StringArgumentType.word())
                    .executes(c -> manual(StringArgumentType.getString(c, "amount"), "+"))))
                .then(ClientCommands.literal("remove").then(ClientCommands.argument("amount", StringArgumentType.word())
                    .executes(c -> manual(StringArgumentType.getString(c, "amount"), "-"))))
        ));
    }

    private int manual(String amount, String sign) {
        Money.parse(sign + "$" + amount).ifPresent(v -> profit += v);
        return 1;
    }

    private static boolean onDonut() {
        var server = Minecraft.getInstance().getCurrentServer();
        return server != null && server.ip.toLowerCase(Locale.ROOT).contains("donutsmp");
    }

    private void onMessage(String raw, boolean overlay) {
        if (!onDonut()) return;
        String text = Money.clean(raw);
        OptionalDouble change = Money.parse(text);

        // Keep recent lines that mention money, so unrecognised wording can be found with /profit log.
        if (text.contains("$")) {
            moneyLines.addLast((change.isPresent() ? "[OK] " : "[??] ") + text);
            if (moneyLines.size() > 10) moneyLines.removeFirst();
        }
        if (change.isEmpty()) return;

        // The action bar is re-sent while visible, and a line can show in both chat and action bar: count once.
        long now = System.currentTimeMillis();
        boolean duplicate = text.equals(lastText) && now - lastTime < 1500 && (overlay || lastOverlay);
        lastText = text;
        lastOverlay = overlay;
        lastTime = now;
        if (!duplicate) profit += change.getAsDouble();
    }
}
