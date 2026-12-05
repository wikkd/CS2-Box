package com.reclizer.csgobox.box;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;

/**
 * Lands the box / price configs a server hands out on login in the joining
 * player's own {@code config/csbox/} (the client side of
 * {@code PacketSyncConfigFiles}).
 *
 * <p>What a pull writes is inert everywhere but on the server it came from:</p>
 * <ul>
 *   <li>every pulled box file gets {@code "scope": {"only": [<server key>]}}
 *       — whatever scope the server's original carried;</li>
 *   <li>every pulled price tier is rewritten as
 *       {@code {"price": ..., "scope": {"only": [<server key>]}}}.</li>
 * </ul>
 *
 * <p>Nothing of the player's own is ever replaced. A same-named local box
 * file, or a local price key, the player wrote themselves is skipped. The
 * only things refreshed are copies this store wrote earlier that the player
 * has not taken hold of since — listed in the ledger
 * {@code config/csbox/_pulled.json}
 * ({@code {"<server key>": {"boxes": [...], "prices": [...]}}}) <i>and</i>
 * still carrying this server's scope. A hand-written {@code "only"} rule (a
 * server author's local copy of their own box) fails the ledger test; a
 * pulled copy whose scope the player rewrote fails the scope test — either
 * way it is left alone for good. When prices are merely added to an existing
 * table the table's bytes are kept and the entries appended; it is only
 * re-serialized when a previously pulled price really changed.</p>
 *
 * <p>Trust boundary: the server is remote input. File names must be plain
 * box file names ({@link #isBoxFileName}: no path separators, no {@code _}
 * prefix — so {@code _prices.json} / {@code _server.json} can never arrive
 * as a "box"), content must be a JSON object, price values must parse
 * cleanly, and the {@link Receiver} enforces the wire limits.</p>
 *
 * <p>Pure Java (CONSTRAINT-001), Java 17 language level (the legacy platforms
 * recompile this source). Never throws.</p>
 */
public final class RemoteConfigStore {

    /** Ledger of what was pulled from which server; underscore = never a box. */
    public static final String LEDGER_FILE = "_pulled.json";

    /** A file name this store accepts as a box: a plain box id + ".json". */
    private static final Pattern BOX_FILE_NAME = Pattern.compile("[a-z0-9][a-z0-9_.-]*\\.json");

    /** Key of the one-entry table a tagged price value is probed against. */
    private static final String PROBE_KEY = "minecraft:probe";

    /** Wire kinds carried by the platform {@code PacketSyncConfigFiles}. */
    public static final int KIND_BOX = 0;
    public static final int KIND_PRICES = 1;
    public static final int KIND_END = 2;

    /** Characters per packet: under the 32767-byte UTF limit of a packet
     *  string even for characters that encode to 3 bytes. */
    public static final int CHUNK_CHARS = 30_000;
    /** Box files one server may hand out. */
    public static final int MAX_FILES = 512;
    /** Longest accepted file name / identity key on the wire. */
    public static final int MAX_NAME_LENGTH = 128;
    /** Chunks one file may span (= {@link #CHUNK_CHARS} × this per file). */
    public static final int MAX_CHUNKS_PER_FILE = 1024;
    /** Whole-stream budget; past it the sender stops and logs. */
    public static final int MAX_TOTAL_CHARS = 8_000_000;

    private static final Logger LOGGER = LoggerFactory.getLogger(RemoteConfigStore.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private RemoteConfigStore() {
    }

    /** What one pull did; every counter is 0 when nothing was written. */
    public record Result(
            int boxesWritten,
            int boxesRefreshed,
            int boxesSkipped,
            int pricesAdded,
            int pricesRefreshed,
            int pricesSkipped
    ) {
        public static final Result NONE = new Result(0, 0, 0, 0, 0, 0);

        /** True when at least one file was written — the only case that is
         *  worth telling the player about. */
        public boolean wroteAnything() {
            return boxesWritten + boxesRefreshed + pricesAdded + pricesRefreshed > 0;
        }

        public int boxes() {
            return boxesWritten + boxesRefreshed;
        }

        public int prices() {
            return pricesAdded + pricesRefreshed;
        }
    }

    /** One completed stream, as the {@link Receiver} hands it to {@link #apply}. */
    public record Pull(String serverKey, Map<String, String> boxes, String prices) {
    }

    // ------------------------------------------------------------------
    // Server side: stream the configs to one joining player.
    // ------------------------------------------------------------------

    /** Receives one packet's worth of the stream (the platform wraps it in
     *  its {@code PacketSyncConfigFiles}). */
    public interface Sender {
        void send(int streamId, String serverKey, int kind, String fileName,
                  int index, int count, String text);
    }

    /** Outcome of {@link #stream}. */
    public record Stats(int files, long chars, boolean truncated) {
    }

    /**
     * Streams the raw text of the given boxes' config files and of
     * {@code _prices.json} to {@code sender}, chunk by chunk, then closes
     * the stream with a {@link #KIND_END} packet. Files that cannot be read
     * are skipped with a log; the total stops at {@link #MAX_TOTAL_CHARS}.
     *
     * @param boxStems file stems ({@code weapon_supply_box} for
     *                 {@code weapon_supply_box.json}) of the boxes to send
     */
    public static Stats stream(Path boxesDir, Collection<String> boxStems,
                               String serverKey, Sender sender) {
        int streamId = ThreadLocalRandom.current().nextInt();
        int files = 0;
        long chars = 0;
        boolean truncated = false;
        for (String stem : new ArrayList<>(boxStems)) {
            String name = stem + ".json";
            if (!isBoxFileName(name)) {
                continue;
            }
            String text = readFile(boxesDir.resolve(name));
            if (text == null) {
                continue;
            }
            if (chars + text.length() > MAX_TOTAL_CHARS) {
                truncated = true;
                break;
            }
            sendChunked(sender, streamId, serverKey, KIND_BOX, name, text);
            chars += text.length();
            files++;
        }
        if (!truncated) {
            String prices = readFile(boxesDir.resolve(PriceTable.FILE_NAME));
            if (prices != null) {
                if (chars + prices.length() > MAX_TOTAL_CHARS) {
                    truncated = true;
                } else {
                    sendChunked(sender, streamId, serverKey, KIND_PRICES,
                            PriceTable.FILE_NAME, prices);
                    chars += prices.length();
                    files++;
                }
            }
        }
        sender.send(streamId, serverKey, KIND_END, "", 0, 1, "");
        return new Stats(files, chars, truncated);
    }

    private static String readFile(Path file) {
        try {
            if (!Files.isRegularFile(file)) {
                return null;
            }
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Config sync: cannot read {}, skipping: {}", file, e.getMessage());
            return null;
        }
    }

    private static void sendChunked(Sender sender, int streamId, String serverKey, int kind,
                                    String fileName, String text) {
        int count = (text.length() + CHUNK_CHARS - 1) / CHUNK_CHARS;
        for (int index = 0; index < count; index++) {
            String chunk = text.substring(index * CHUNK_CHARS, Math.min(text.length(), (index + 1) * CHUNK_CHARS));
            sender.send(streamId, serverKey, kind, fileName, index, count, chunk);
        }
    }

    /** True for a name this store deals with: a plain box id + ".json". */
    public static boolean isBoxFileName(String name) {
        if (name == null || name.length() > MAX_NAME_LENGTH) {
            return false;
        }
        return BOX_FILE_NAME.matcher(name).matches();
    }

    // ------------------------------------------------------------------
    // Client side: reassemble one stream.
    // ------------------------------------------------------------------

    /**
     * Reassembles the packets of one server's config stream. Feed it every
     * {@code PacketSyncConfigFiles}; {@link #accept} returns the finished
     * {@link Pull} exactly once, when the end packet arrives. A new
     * {@code streamId} starts over (a connection that dropped mid-stream),
     * and any protocol violation — bad chunk order, over a limit, a foreign
     * server key — abandons that stream instead of risking a half pull.
     * Never throws.
     */
    public static final class Receiver {

        private final Logger logger;

        private int streamId;
        private String serverKey;
        private final Map<String, StringBuilder> boxes = new LinkedHashMap<>();
        private StringBuilder prices;
        private long chars;

        // The file currently being received.
        private boolean receiving;
        private boolean receivingPrices;
        private String receivingName;
        private int receivedChunks;
        private int announcedChunks;

        private boolean active;
        private boolean failed;
        private boolean finished;

        public Receiver(Logger logger) {
            this.logger = logger;
        }

        /** See the class comment. */
        public synchronized Pull accept(int streamId, String serverKey, int kind,
                                        String fileName, int index, int count, String text) {
            if (!active || streamId != this.streamId) {
                reset();
                active = true;
                this.streamId = streamId;
                this.serverKey = serverKey;
            }
            if (failed || finished) {
                return null;
            }
            try {
                if (serverKey == null || !serverKey.equals(this.serverKey)) {
                    return fail("mixed server keys in one stream");
                }
                chars += text.length();
                if (chars > MAX_TOTAL_CHARS) {
                    return fail("stream over the " + MAX_TOTAL_CHARS + " character budget");
                }
                switch (kind) {
                    case KIND_BOX, KIND_PRICES -> receiveFile(kind, fileName, index, count, text);
                    case KIND_END -> {
                        if (receiving) {
                            return fail("end packet inside an unfinished file");
                        }
                        Map<String, String> done = new LinkedHashMap<>();
                        for (Map.Entry<String, StringBuilder> e : boxes.entrySet()) {
                            done.put(e.getKey(), e.getValue().toString());
                        }
                        Pull pull = new Pull(serverKey, done, prices == null ? null : prices.toString());
                        // Delivered: the rest of this stream is ignored, so a
                        // repeated end packet can never deliver an empty pull.
                        boxes.clear();
                        prices = null;
                        finished = true;
                        return pull;
                    }
                    default -> {
                        return fail("unknown packet kind " + kind);
                    }
                }
            } catch (RuntimeException e) {
                return fail("malformed packet: " + e);
            }
            return null;
        }

        private void receiveFile(int kind, String fileName, int index, int count, String text) {
            boolean pricesKind = kind == KIND_PRICES;
            if (!receiving || pricesKind != receivingPrices
                    || (!pricesKind && !fileName.equals(receivingName))) {
                if (receiving) {
                    // Switching files mid-way would silently truncate the one
                    // left behind, so the files of a stream never interleave.
                    fail("'" + fileName + "' starts before the previous file is complete");
                    return;
                }
                if (index != 0) {
                    fail("file starts at chunk " + index);
                    return;
                }
                if (count < 1 || count > MAX_CHUNKS_PER_FILE) {
                    fail("file announces " + count + " chunks (max " + MAX_CHUNKS_PER_FILE + ")");
                    return;
                }
                if (pricesKind) {
                    prices = new StringBuilder();
                } else {
                    if (!isBoxFileName(fileName)) {
                        fail("'" + fileName + "' is not a box file name");
                        return;
                    }
                    if (!boxes.containsKey(fileName) && boxes.size() >= MAX_FILES) {
                        fail("stream carries more than " + MAX_FILES + " box files");
                        return;
                    }
                    boxes.put(fileName, new StringBuilder());
                }
                receiving = true;
                receivingPrices = pricesKind;
                receivingName = pricesKind ? null : fileName;
                receivedChunks = 0;
                announcedChunks = count;
            }
            if (index != receivedChunks) {
                fail("chunk " + index + " of '" + fileName + "' arrived where "
                        + receivedChunks + " was expected");
                return;
            }
            if (count != announcedChunks) {
                fail("chunk count of '" + fileName + "' changed mid-file");
                return;
            }
            if (receivingPrices) {
                prices.append(text);
            } else {
                boxes.get(receivingName).append(text);
            }
            receivedChunks++;
            if (receivedChunks == announcedChunks) {
                receiving = false;
            }
        }

        private Pull fail(String reason) {
            failed = true;
            logger.warn("Config sync from '{}' dropped: {}", serverKey, reason);
            return null;
        }

        private void reset() {
            boxes.clear();
            prices = null;
            chars = 0;
            receiving = false;
            receivingPrices = false;
            receivingName = null;
            receivedChunks = 0;
            announcedChunks = 0;
            active = false;
            failed = false;
            finished = false;
        }
    }

    // ------------------------------------------------------------------
    // Client side: land a finished pull on disk.
    // ------------------------------------------------------------------

    /**
     * Writes a finished {@link Pull} into {@code boxesDir} (see the class
     * comment for what is and is not touched). The caller runs this inside
     * the box file watcher's suppression window, so the writes are not
     * mistaken for the owner's edits. Never throws.
     */
    public static synchronized Result apply(Path boxesDir, String serverKey,
                                            Map<String, String> boxTexts, String pricesText) {
        if (serverKey == null || serverKey.isBlank() || serverKey.length() > ScopeRule.MAX_KEY_LENGTH) {
            LOGGER.warn("Config sync: no usable server key, nothing stored");
            return Result.NONE;
        }
        String key = serverKey.trim();
        try {
            Files.createDirectories(boxesDir);
        } catch (IOException | RuntimeException e) {
            LOGGER.error("Config sync: cannot create {}: {}", boxesDir, e.getMessage());
            return Result.NONE;
        }

        Ledger ledger = Ledger.load(boxesDir);
        boolean ledgerDirty = false;
        int written = 0;
        int refreshed = 0;
        int skipped = 0;
        Set<String> ledgerBoxes = ledger.boxes(key);

        Map<String, String> boxes = boxTexts == null ? Map.of() : boxTexts;
        for (Map.Entry<String, String> e : boxes.entrySet()) {
            String name = e.getKey();
            JsonObject pulled = parseObject(e.getValue());
            if (!isBoxFileName(name) || pulled == null) {
                skipped++;
                continue;
            }
            pulled.add("scope", only(key));
            Path target = boxesDir.resolve(name);
            boolean exists;
            String existing;
            try {
                exists = Files.exists(target);
                existing = exists ? Files.readString(target, StandardCharsets.UTF_8) : null;
            } catch (IOException | RuntimeException io) {
                skipped++;
                continue;
            }
            if (exists) {
                JsonObject current = parseObject(existing);
                boolean ours = ledgerBoxes.contains(name)
                        && current != null && isPulledScope(current.get("scope"), key);
                if (!ours) {
                    // The player's own file of that name, or a pulled copy
                    // they made their own: never replaced, never ours again.
                    skipped++;
                    ledgerDirty |= ledgerBoxes.remove(name);
                    continue;
                }
                if (current.equals(pulled)) {
                    continue;
                }
                if (write(target, GSON.toJson(pulled) + "\n")) {
                    refreshed++;
                } else {
                    skipped++;
                    continue;
                }
            } else if (write(target, GSON.toJson(pulled) + "\n")) {
                written++;
            } else {
                skipped++;
                continue;
            }
            ledgerDirty |= ledgerBoxes.add(name);
        }

        int pricesAdded = 0;
        int pricesRefreshed = 0;
        int pricesSkipped = 0;
        if (pricesText != null) {
            JsonObject serverTable = parseObject(pricesText);
            if (serverTable == null) {
                LOGGER.warn("Config sync: {} from '{}' is not a JSON object, prices not merged",
                        PriceTable.FILE_NAME, key);
                pricesSkipped = 1;
            } else {
                Path target = boxesDir.resolve(PriceTable.FILE_NAME);
                boolean localExists = false;
                JsonObject local;
                String localText = null;
                try {
                    localExists = Files.exists(target);
                    if (localExists) {
                        localText = Files.readString(target, StandardCharsets.UTF_8);
                    }
                    local = localExists ? parseObject(localText) : new JsonObject();
                } catch (IOException | RuntimeException io) {
                    local = null;
                }
                if (local == null) {
                    LOGGER.warn("Config sync: local {} is unreadable or not a JSON object, prices not merged",
                            PriceTable.FILE_NAME);
                    pricesSkipped = serverTable.size();
                } else {
                    Set<String> ledgerPrices = ledger.prices(key);
                    List<Map.Entry<String, JsonElement>> added = new ArrayList<>();
                    boolean reformat = false;
                    for (Map.Entry<String, JsonElement> e : serverTable.entrySet()) {
                        String priceKey = e.getKey();
                        // The server's own loader drops a malformed entry, so
                        // that item is unpriced over there: drop it here too.
                        if (!PriceTable.isValidKey(priceKey) || !isPriceValue(e.getValue())) {
                            pricesSkipped++;
                            continue;
                        }
                        JsonElement tagged = tagTiers(e.getValue(), key);
                        if (tagged == null || !isPriceValue(tagged)) {
                            pricesSkipped++;
                            continue;
                        }
                        boolean had = local.has(priceKey);
                        if (had) {
                            boolean ours = ledgerPrices.contains(priceKey)
                                    && isPulledPrice(local.get(priceKey), key);
                            if (!ours) {
                                // The player's own price for that item, or a
                                // pulled one they rewrote: never replaced.
                                pricesSkipped++;
                                ledgerDirty |= ledgerPrices.remove(priceKey);
                                continue;
                            }
                            if (local.get(priceKey).equals(tagged)) {
                                continue;
                            }
                            reformat = true;
                            pricesRefreshed++;
                        } else {
                            pricesAdded++;
                            added.add(Map.entry(priceKey, tagged));
                        }
                        local.add(priceKey, tagged);
                        ledgerPrices.add(priceKey);
                    }
                    if (pricesAdded + pricesRefreshed > 0) {
                        String content;
                        if (localExists && !reformat && added.size() == pricesAdded) {
                            // Pure additions: keep the player's bytes, append.
                            content = appendEntries(localText, added, local);
                            if (content == null) {
                                content = GSON.toJson(local) + "\n";
                            }
                        } else {
                            content = GSON.toJson(local) + "\n";
                        }
                        if (write(target, content)) {
                            ledgerDirty = true;
                        } else {
                            pricesAdded = 0;
                            pricesRefreshed = 0;
                        }
                    }
                }
            }
        }

        if (ledgerDirty) {
            ledger.save(boxesDir);
        }
        return new Result(written, refreshed, skipped, pricesAdded, pricesRefreshed, pricesSkipped);
    }

    private static JsonObject only(String key) {
        return ScopeRule.only(List.of(key)).toJson();
    }

    /** True when {@code scope} is exactly {@code {"only": [key]}} — the mark
     *  this store leaves on everything it writes. */
    private static boolean isPulledScope(JsonElement scope, String key) {
        ScopeRule.Parsed parsed = ScopeRule.parse(scope);
        return parsed.rule() != null && parsed.rule().isOnlyKey(key);
    }

    /** True when the local value is one this store wrote for {@code key}: a
     *  single scoped entry, or a tier list of nothing but scoped entries. */
    private static boolean isPulledPrice(JsonElement value, String key) {
        if (value.isJsonObject()) {
            return value.getAsJsonObject().has("price")
                    && isPulledScope(value.getAsJsonObject().get("scope"), key);
        }
        if (value.isJsonArray()) {
            JsonArray arr = value.getAsJsonArray();
            if (arr.isEmpty()) {
                return false;
            }
            for (JsonElement tier : arr) {
                if (!tier.isJsonObject() || !isPulledPrice(tier, key)) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    /**
     * {@code text} with {@code added} appended to its top-level object. Every
     * byte of {@code text} stays — layout, quotes, even the comments lenient
     * JSON allows: the separator comma goes in right after the last member
     * value, and the new entries follow the last one inside the brace.
     * Returns {@code null} when the text cannot be extended that way or the
     * result would not read back as {@code expected} — the caller then
     * re-serializes.
     */
    static String appendEntries(String text, List<Map.Entry<String, JsonElement>> added,
                                JsonObject expected) {
        int[] at = insertionPoint(text);
        if (at == null) {
            return null;
        }
        StringBuilder out = new StringBuilder(text.length() + 64 * added.size());
        out.append(text, 0, at[1]);
        if (at[2] == 1) {
            out.append(',');
        }
        out.append(text, at[1], at[0]);
        boolean first = true;
        for (Map.Entry<String, JsonElement> e : added) {
            if (!first) {
                out.append(',');
            }
            // The key goes through Gson so a variant suffix with quotes or
            // escapes in it cannot break the file.
            out.append('\n').append("  ").append(new JsonPrimitive(e.getKey())).append(": ");
            String value = GSON.toJson(e.getValue());
            int lineStart = 0;
            while (true) {
                int nl = value.indexOf('\n', lineStart);
                if (nl < 0) {
                    out.append(value, lineStart, value.length());
                    break;
                }
                out.append(value, lineStart, nl).append('\n').append("  ");
                lineStart = nl + 1;
            }
            first = false;
        }
        out.append('\n').append('}').append(text, at[0] + 1, text.length());
        if (!expected.equals(parseObject(out.toString()))) {
            return null;
        }
        return out.toString();
    }

    /**
     * Where new members go in a JSON text Gson already accepted as an object:
     * {@code {close, at, comma}} — the index of the top-level closing brace,
     * the index right after the last member value inside it (right after the
     * opening brace for an empty object), and 1 when a comma is needed before
     * another member. Null when the text does not scan. Reads strings (double
     * and single quoted), both comment forms and trailing commas the way
     * lenient JSON does.
     */
    private static int[] insertionPoint(String text) {
        int depth = 0;
        int at = -1;
        boolean members = false;
        boolean afterComma = false;
        int length = text.length();
        int i = 0;
        while (i < length) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            if (c == '"' || c == '\'') {
                int end = endOfString(text, i, c);
                if (end < 0) {
                    return null;
                }
                i = end + 1;
            } else if (c == '/' && i + 1 < length && text.charAt(i + 1) == '/') {
                int nl = text.indexOf('\n', i + 2);
                if (nl < 0) {
                    return null;
                }
                i = nl + 1;
                continue;
            } else if (c == '/' && i + 1 < length && text.charAt(i + 1) == '*') {
                int end = text.indexOf("*/", i + 2);
                if (end < 0) {
                    return null;
                }
                i = end + 2;
                continue;
            } else if (c == '#') {
                // Lenient JSON also knows shell-style line comments.
                int nl = text.indexOf('\n', i + 1);
                if (nl < 0) {
                    return null;
                }
                i = nl + 1;
                continue;
            } else if (c == '{' || c == '[') {
                depth++;
                i++;
                if (depth == 1) {
                    at = i;
                    afterComma = false;
                }
                continue;
            } else if (c == '}' || c == ']') {
                depth--;
                i++;
                if (depth == 0) {
                    return c == '}' ? new int[]{i - 1, at, members && !afterComma ? 1 : 0} : null;
                }
                if (depth == 1) {
                    at = i;
                    members = true;
                    afterComma = false;
                }
                continue;
            } else {
                // A primitive, an unquoted name, a comma or a colon: up to
                // the next delimiter (always at least this character).
                int j = i + 1;
                while (j < length && !isDelimiter(text.charAt(j))) {
                    j++;
                }
                i = j;
            }
            if (depth == 1) {
                if (c == ',') {
                    afterComma = true;
                } else if (c != ':') {
                    at = i;
                    members = true;
                    afterComma = false;
                }
            }
        }
        return null;
    }

    private static boolean isDelimiter(char c) {
        return Character.isWhitespace(c) || c == ',' || c == ':' || c == '{' || c == '}'
                || c == '[' || c == ']' || c == '"' || c == '\'' || c == '/';
    }

    /** Index of the {@code quote} closing the string that opens at {@code open}. */
    private static int endOfString(String text, int open, char quote) {
        for (int i = open + 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == quote) {
                return i;
            }
        }
        return -1;
    }

    /**
     * One server price value with every tier limited to {@code key}: a price
     * becomes {@code {"price": ..., "scope": {"only": [key]}}}, a tier list a
     * list of such objects. Null for anything that is not a price value.
     */
    private static JsonElement tagTiers(JsonElement value, String key) {
        if (value.isJsonArray()) {
            JsonArray arr = value.getAsJsonArray();
            boolean tierList = false;
            for (JsonElement element : arr) {
                tierList |= element.isJsonObject();
            }
            if (tierList) {
                JsonArray out = new JsonArray();
                for (JsonElement element : arr) {
                    JsonElement tier = tagTier(element, key);
                    if (tier == null) {
                        return null;
                    }
                    out.add(tier);
                }
                return out;
            }
        }
        return tagTier(value, key);
    }

    private static JsonElement tagTier(JsonElement element, String key) {
        JsonObject out = new JsonObject();
        if (element.isJsonObject()) {
            if (!element.getAsJsonObject().has("price")) {
                return null;
            }
            out.add("price", element.getAsJsonObject().get("price"));
        } else if (element.isJsonPrimitive() || element.isJsonArray()) {
            out.add("price", element);
        } else {
            return null;
        }
        out.add("scope", only(key));
        return out;
    }

    /** True when {@code value} is a well-formed price value (a price, a
     *  range, a {@code {price, scope}} entry or a tier list of those). */
    private static boolean isPriceValue(JsonElement value) {
        JsonObject probe = new JsonObject();
        probe.add(PROBE_KEY, value);
        List<String> issues = new ArrayList<>();
        PriceTable.parseEntries(probe, issues);
        return issues.isEmpty();
    }

    private static JsonObject parseObject(String text) {
        try {
            JsonElement root = JsonParser.parseString(text);
            return root.isJsonObject() ? root.getAsJsonObject() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Temp-file + atomic (or fallback replace) write; never leaves a *.tmp. */
    private static boolean write(Path target, String content) {
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        try {
            Files.writeString(tmp, content, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.error("Config sync: cannot write {}: {}", target, e.getMessage());
            try {
                Files.deleteIfExists(tmp);
            } catch (IOException ignored) {
                // best effort — the temp name is never scanned as a box
            }
            return false;
        }
    }

    /**
     * The {@code _pulled.json} ledger: which box files and price keys this
     * store wrote for which server key. Only those are ever refreshed.
     */
    private static final class Ledger {

        private final Map<String, Set<String>> boxes = new LinkedHashMap<>();
        private final Map<String, Set<String>> prices = new LinkedHashMap<>();

        /** The ledger on disk; a missing or unreadable one starts empty. */
        static Ledger load(Path boxesDir) {
            Ledger ledger = new Ledger();
            String text = readFile(boxesDir.resolve(LEDGER_FILE));
            JsonObject root = text == null ? null : parseObject(text);
            if (root == null) {
                return ledger;
            }
            for (Map.Entry<String, JsonElement> e : root.entrySet()) {
                if (!e.getValue().isJsonObject()) {
                    continue;
                }
                JsonObject entry = e.getValue().getAsJsonObject();
                ledger.boxes.put(e.getKey(), readNames(entry, "boxes"));
                ledger.prices.put(e.getKey(), readNames(entry, "prices"));
            }
            return ledger;
        }

        /** Box file names pulled from {@code key} (live set, created on demand). */
        Set<String> boxes(String key) {
            return boxes.computeIfAbsent(key, k -> new LinkedHashSet<>());
        }

        /** Price keys pulled from {@code key} (live set, created on demand). */
        Set<String> prices(String key) {
            return prices.computeIfAbsent(key, k -> new LinkedHashSet<>());
        }

        void save(Path boxesDir) {
            JsonObject out = new JsonObject();
            Set<String> keys = new LinkedHashSet<>(boxes.keySet());
            keys.addAll(prices.keySet());
            for (String key : keys) {
                JsonObject entry = new JsonObject();
                entry.add("boxes", toJsonArray(boxes.getOrDefault(key, Set.of())));
                entry.add("prices", toJsonArray(prices.getOrDefault(key, Set.of())));
                out.add(key, entry);
            }
            write(boxesDir.resolve(LEDGER_FILE), GSON.toJson(out) + "\n");
        }

        private static Set<String> readNames(JsonObject entry, String field) {
            Set<String> names = new LinkedHashSet<>();
            JsonElement arr = entry.get(field);
            if (arr != null && arr.isJsonArray()) {
                for (JsonElement e : arr.getAsJsonArray()) {
                    if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
                        names.add(e.getAsString());
                    }
                }
            }
            return names;
        }

        private static JsonArray toJsonArray(Set<String> names) {
            JsonArray arr = new JsonArray();
            for (String name : names) {
                arr.add(name);
            }
            return arr;
        }
    }
}
