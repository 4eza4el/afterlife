package mod.afterlife;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Настройки и состояние игроков в JSON. */
public final class Store {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static class Cure {
        public String item = "minecraft:golden_apple";
        public String effect = "minecraft:weakness";
    }

    /** config/afterlife.json: чем лечить каждый вид нежити, меняется без пересборки. */
    public static class Config {
        public boolean onlyHardcore = true;
        public int statueMinutes = 10;
        public int statueRadius = 16;
        public String statueReviveItem = "minecraft:totem_of_undying";
        public Map<String, Cure> cures = new HashMap<>(Map.of(
                "zombie", new Cure(), "skeleton", new Cure(), "creeper", new Cure()));
    }

    public enum Mode { OTHERWORLD, UNDEAD, STATUE }

    public static class Soul {
        public Mode mode = Mode.OTHERWORLD;
        public long diedAt;
        public String mobType;
        public UUID mob;    // оболочка нежити
        public UUID statue;
        public String dim;  // где сейчас оболочка или статуя
        public double x, y, z;
    }

    public static class Pet {
        public String type;
        public String name;
    }

    public static class State {
        public Map<UUID, Soul> souls = new HashMap<>();
        public Map<UUID, List<Pet>> pets = new HashMap<>();
        public Set<String> decorated = new HashSet<>();
    }

    public static <T> T load(Path file, Class<T> type, T fallback) {
        try {
            if (Files.exists(file)) return GSON.fromJson(Files.readString(file), type);
        } catch (IOException e) {
            throw new IllegalStateException("Не читается " + file, e);
        }
        return fallback;
    }

    public static void save(Path file, Object data) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(data));
        } catch (IOException e) {
            throw new IllegalStateException("Не сохраняется " + file, e);
        }
    }
}
