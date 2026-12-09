package net.mappleproject.votify.platform;

import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Platform-neutral YAML configuration wrapper powered by SnakeYAML.
 */
public class YamlConfigAdapter {

    private final Yaml yaml;
    private Map<String, Object> root = new LinkedHashMap<>();

    public YamlConfigAdapter() {
        LoaderOptions loaderOptions = new LoaderOptions();
        loaderOptions.setAllowDuplicateKeys(false);
        DumperOptions dumperOptions = new DumperOptions();
        dumperOptions.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        dumperOptions.setPrettyFlow(true);
        dumperOptions.setIndent(2);
        this.yaml = new Yaml(new SafeConstructor(loaderOptions), new org.yaml.snakeyaml.representer.Representer(dumperOptions), dumperOptions);
    }

    @SuppressWarnings("unchecked")
    public synchronized void loadFromString(String content) {
        if (content == null || content.isBlank()) {
            this.root = new LinkedHashMap<>();
            return;
        }
        Object loaded = yaml.load(content);
        if (loaded instanceof Map<?, ?> map) {
            this.root = normalizeMap((Map<Object, Object>) map);
        } else {
            this.root = new LinkedHashMap<>();
        }
    }

    public synchronized void load(Path path) throws IOException {
        if (path == null || !Files.exists(path)) {
            this.root = new LinkedHashMap<>();
            return;
        }
        String content = Files.readString(path, StandardCharsets.UTF_8);
        loadFromString(content);
    }

    public synchronized void load(InputStream stream) throws IOException {
        if (stream == null) {
            this.root = new LinkedHashMap<>();
            return;
        }
        String content = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        loadFromString(content);
    }

    public synchronized void save(Path path) throws IOException {
        if (path.getParent() != null) {
            Files.createDirectories(path.getParent());
        }
        String serialized = yaml.dump(root);
        Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
        Files.writeString(tmp, serialized, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicEx) {
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public synchronized boolean contains(String path) {
        return getRaw(path) != null;
    }

    public synchronized Object getRaw(String path) {
        if (path == null || path.isEmpty()) {
            return root;
        }
        String[] parts = path.split("\\.");
        Object current = root;
        for (String part : parts) {
            if (!(current instanceof Map<?, ?> map)) {
                return null;
            }
            current = map.get(part);
            if (current == null) {
                return null;
            }
        }
        return current;
    }

    @SuppressWarnings("unchecked")
    public synchronized void set(String path, Object value) {
        if (path == null || path.isEmpty()) {
            return;
        }
        String[] parts = path.split("\\.");
        Map<String, Object> current = root;
        for (int i = 0; i < parts.length - 1; i++) {
            Object next = current.get(parts[i]);
            if (next instanceof Map<?, ?>) {
                current = (Map<String, Object>) next;
            } else {
                if (value == null) {
                    return;
                }
                Map<String, Object> created = new LinkedHashMap<>();
                current.put(parts[i], created);
                current = created;
            }
        }
        if (value == null) {
            current.remove(parts[parts.length - 1]);
        } else {
            current.put(parts[parts.length - 1], value);
        }
    }

    public synchronized String getString(String path, String def) {
        Object val = getRaw(path);
        return val != null ? String.valueOf(val) : def;
    }

    public synchronized int getInt(String path, int def) {
        Object val = getRaw(path);
        if (val instanceof Number num) {
            return num.intValue();
        }
        if (val instanceof String s) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    public synchronized long getLong(String path, long def) {
        Object val = getRaw(path);
        if (val instanceof Number num) {
            return num.longValue();
        }
        if (val instanceof String s) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    public synchronized double getDouble(String path, double def) {
        Object val = getRaw(path);
        if (val instanceof Number num) {
            return num.doubleValue();
        }
        if (val instanceof String s) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    public synchronized boolean getBoolean(String path, boolean def) {
        Object val = getRaw(path);
        if (val instanceof Boolean b) {
            return b;
        }
        if (val instanceof String s) {
            if (s.equalsIgnoreCase("true")) return true;
            if (s.equalsIgnoreCase("false")) return false;
        }
        return def;
    }

    public synchronized List<String> getStringList(String path) {
        Object val = getRaw(path);
        if (val instanceof List<?> list) {
            List<String> out = new ArrayList<>(list.size());
            for (Object o : list) {
                if (o != null) {
                    out.add(String.valueOf(o));
                }
            }
            return out;
        }
        return new ArrayList<>();
    }

    public synchronized Set<String> getKeys(String path) {
        Object target = (path == null || path.isEmpty()) ? root : getRaw(path);
        if (!(target instanceof Map<?, ?> map)) {
            return Collections.emptySet();
        }
        Set<String> keys = new LinkedHashSet<>();
        for (Object key : map.keySet()) {
            if (key != null) {
                keys.add(String.valueOf(key));
            }
        }
        return keys;
    }

    /**
     * Merges missing keys from a default YAML stream without overwriting user-configured values.
     */
    @SuppressWarnings("unchecked")
    public synchronized boolean mergeDefaults(InputStream defaultsStream) throws IOException {
        if (defaultsStream == null) {
            return false;
        }
        YamlConfigAdapter defaults = new YamlConfigAdapter();
        defaults.load(defaultsStream);
        return mergeMaps(this.root, defaults.root);
    }

    @SuppressWarnings("unchecked")
    private static boolean mergeMaps(Map<String, Object> target, Map<String, Object> defaults) {
        boolean changed = false;
        for (Map.Entry<String, Object> entry : defaults.entrySet()) {
            String key = entry.getKey();
            Object defVal = entry.getValue();
            Object curVal = target.get(key);
            if (curVal == null) {
                target.put(key, defVal);
                changed = true;
            } else if (curVal instanceof Map<?, ?> && defVal instanceof Map<?, ?>) {
                if (mergeMaps((Map<String, Object>) curVal, (Map<String, Object>) defVal)) {
                    changed = true;
                }
            }
        }
        return changed;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> normalizeMap(Map<Object, Object> source) {
        Map<String, Object> normalized = new LinkedHashMap<>();
        for (Map.Entry<Object, Object> entry : source.entrySet()) {
            if (entry.getKey() == null) continue;
            String key = String.valueOf(entry.getKey());
            Object value = entry.getValue();
            if (value instanceof Map<?, ?> nested) {
                normalized.put(key, normalizeMap((Map<Object, Object>) nested));
            } else {
                normalized.put(key, value);
            }
        }
        return normalized;
    }
}
