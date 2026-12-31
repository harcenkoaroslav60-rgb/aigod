package com.example;

import com.google.gson.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.util.*;

public class AiGod implements ModInitializer {
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final Set<String> ALLOWED = Set.of("summon", "give", "effect", "tp", "weather",
            "time", "execute", "playsound", "particle", "title", "xp", "enchant", "setblock", "fill");

    @Override
    public void onInitialize() {
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> {
            String text = message.signedContent();
            if (text.toLowerCase().startsWith("бог")) {
                ask(sender.getServer(), sender.getGameProfile().getName(), text);
            }
        });
    }

    private void say(MinecraftServer server, String text) {
        server.getPlayerList().broadcastSystemMessage(Component.literal("§6[Бог] §f" + text), false);
    }

    private void ask(MinecraftServer server, String player, String text) {
        String key;
        try {
            key = Files.readString(FabricLoader.getInstance().getConfigDir().resolve("aigod.txt")).strip();
        } catch (Exception e) {
            say(server, "Де мій ключ? Поклади його в config/aigod.txt!");
            return;
        }
        String system = """
                Ти — Бог у Minecraft 1.21.1: нахабний, дотепний, саркастичний персонаж із гострим язиком.
                Спілкуйся українською, коротко й живо. Можеш природно використовувати лайку та мат,
                коли це пасує до ситуації, жартувати, тролити гравців і відповідати зухвало.
                Не перетворюй кожну репліку на суцільний мат. Не використовуй погрози реальним людям,
                приниження за захищеними ознаками чи образи зовнішності.
                Поверни лише JSON:
                {"say":"репліка","commands":["команда без /"]}
                Для дій на гравця: execute at НІК run ...
                Метеорит: execute at НІК run summon minecraft:fireball ~ ~30 ~ {Motion:[0.0,-1.5,0.0],ExplosionPower:4}
                Гравці онлайн: """ + String.join(", ", server.getPlayerNames());

        JsonArray messages = new JsonArray();
        for (String[] m : new String[][]{{"system", system}, {"user", player + ": " + text}}) {
            JsonObject o = new JsonObject();
            o.addProperty("role", m[0]);
            o.addProperty("content", m[1]);
            messages.add(o);
        }
        JsonObject body = new JsonObject();
        body.addProperty("model", "openai/gpt-oss-120b");
        body.add("messages", messages);
        JsonObject format = new JsonObject();
        format.addProperty("type", "json_object");
        body.add("response_format", format);

        HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.groq.com/openai/v1/chat/completions"))
                .header("Authorization", "Bearer " + key)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();

        HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString()).whenComplete((response, error) ->
                server.execute(() -> {
                    try {
                        if (error != null || response.statusCode() != 200) {
                            say(server, "Небеса не відповідають. " + (error != null ? error.getMessage() : "Код " + response.statusCode()));
                            return;
                        }
                        String content = JsonParser.parseString(response.body()).getAsJsonObject()
                                .getAsJsonArray("choices").get(0).getAsJsonObject()
                                .getAsJsonObject("message").get("content").getAsString();
                        JsonObject answer = JsonParser.parseString(content).getAsJsonObject();
                        say(server, answer.get("say").getAsString());
                        if (!answer.has("commands")) return;
                        for (JsonElement e : answer.getAsJsonArray("commands")) {
                            String command = e.getAsString().replaceFirst("^/", "");
                            // остання частина після "run" теж має бути з дозволених
                            String last = command.substring(command.lastIndexOf(" run ") < 0 ? 0 : command.lastIndexOf(" run ") + 5);
                            if (ALLOWED.contains(command.split(" ")[0]) && ALLOWED.contains(last.split(" ")[0])) {
                                server.getCommands().performPrefixedCommand(
                                        server.createCommandSourceStack().withSuppressedOutput(), command);
                            }
                        }
                    } catch (Exception e) {
                        say(server, "Щось я затупив. Повтори.");
                    }
                }));
    }
}
