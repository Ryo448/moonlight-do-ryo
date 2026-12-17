package com.limelight.binding.audio;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-Java protocol helpers for the WebRTC + Opus microphone signaling messages (`0x5512` / `0x5513`)
 * and SDP Opus in-band FEC preferences. Zero Android SDK JSON dependencies so JVM unit tests run directly.
 */
public final class WebRtcMicProtocol {
    public static final int PROTOCOL_VERSION = 1;
    public static final int MIN_GAIN_PERCENT = 0;
    public static final int MAX_GAIN_PERCENT = 300;
    public static final int DEFAULT_GAIN_PERCENT = 100;
    public static final int MAX_SIGNAL_BYTES = 32000;

    private WebRtcMicProtocol() {
    }

    public static final class HostSignal {
        public final int version;
        public final int sid;
        public final String type;
        public final String sdp;
        public final String mid;
        public final int mline;
        public final String candidate;
        public final String state;
        public final String reason;
        public final String statsJson;

        HostSignal(int version, int sid, String type, String sdp, String mid, int mline,
                   String candidate, String state, String reason, String statsJson) {
            this.version = version;
            this.sid = sid;
            this.type = type;
            this.sdp = sdp;
            this.mid = mid;
            this.mline = mline;
            this.candidate = candidate;
            this.state = state;
            this.reason = reason;
            this.statsJson = statsJson;
        }
    }

    public static int clampGainPercent(int gainPercent) {
        return Math.max(MIN_GAIN_PERCENT, Math.min(MAX_GAIN_PERCENT, gainPercent));
    }

    public static String buildOffer(int sid, String sdp, boolean muted, int gainPercent) {
        if (sid <= 0 || sdp == null || sdp.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder(sdp.length() + 128);
        sb.append("{\"v\":").append(PROTOCOL_VERSION)
                .append(",\"sid\":").append(sid)
                .append(",\"type\":\"offer\"")
                .append(",\"sdp\":\"");
        appendEscaped(sb, sdp);
        sb.append("\",\"muted\":").append(muted ? "true" : "false")
                .append(",\"gain\":").append(clampGainPercent(gainPercent))
                .append('}');
        return sb.length() <= MAX_SIGNAL_BYTES ? sb.toString() : null;
    }

    public static String buildCandidate(int sid, String mid, int mline, String candidate) {
        if (sid <= 0 || mline < 0 || candidate == null || candidate.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder(candidate.length() + 96);
        sb.append("{\"v\":").append(PROTOCOL_VERSION)
                .append(",\"sid\":").append(sid)
                .append(",\"type\":\"candidate\"")
                .append(",\"mid\":\"");
        appendEscaped(sb, mid != null ? mid : "");
        sb.append("\",\"mline\":").append(mline)
                .append(",\"candidate\":\"");
        appendEscaped(sb, candidate);
        sb.append("\"}");
        return sb.length() <= MAX_SIGNAL_BYTES ? sb.toString() : null;
    }

    public static String buildMute(int sid, boolean muted) {
        if (sid <= 0) {
            return null;
        }
        return String.format(Locale.US, "{\"v\":%d,\"sid\":%d,\"type\":\"mute\",\"muted\":%s}",
                PROTOCOL_VERSION, sid, muted ? "true" : "false");
    }

    public static String buildGain(int sid, int gainPercent) {
        if (sid <= 0) {
            return null;
        }
        return String.format(Locale.US, "{\"v\":%d,\"sid\":%d,\"type\":\"gain\",\"gain\":%d}",
                PROTOCOL_VERSION, sid, clampGainPercent(gainPercent));
    }

    public static String buildStop(int sid) {
        if (sid <= 0) {
            return null;
        }
        return String.format(Locale.US, "{\"v\":%d,\"sid\":%d,\"type\":\"stop\"}", PROTOCOL_VERSION, sid);
    }

    public static String buildStatsRequest(int sid) {
        if (sid <= 0) {
            return null;
        }
        return String.format(Locale.US, "{\"v\":%d,\"sid\":%d,\"type\":\"stats_req\"}", PROTOCOL_VERSION, sid);
    }

    /**
     * Rewrite SDP `a=fmtp` lines for Opus payload types so RFC 7587 in-band FEC is enabled,
     * DTX is disabled (continuous frame cadence), mono capture is signaled cleanly, and bitrate is 64 kbps.
     */
    public static String preferOpusFec(String sdp) {
        if (sdp == null || sdp.isEmpty()) {
            return sdp;
        }
        String lineSep = sdp.contains("\r\n") ? "\r\n" : "\n";
        String[] rawLines = sdp.split("\\r?\\n", -1);

        List<String> opusPayloadTypes = new ArrayList<>();
        for (String line : rawLines) {
            if (line.startsWith("a=rtpmap:") && line.toLowerCase(Locale.US).contains(" opus/48000")) {
                int spaceIdx = line.indexOf(' ');
                if (spaceIdx > 9) {
                    opusPayloadTypes.add(line.substring(9, spaceIdx));
                }
            }
        }
        if (opusPayloadTypes.isEmpty()) {
            return sdp;
        }

        Map<String, Boolean> updatedFmtp = new HashMap<>();
        List<String> outLines = new ArrayList<>(rawLines.length + opusPayloadTypes.size());

        for (String line : rawLines) {
            String replaced = line;
            for (String pt : opusPayloadTypes) {
                String prefix = "a=fmtp:" + pt + " ";
                if (line.startsWith(prefix)) {
                    replaced = prefix + mergeOpusFmtpParams(line.substring(prefix.length()));
                    updatedFmtp.put(pt, Boolean.TRUE);
                    break;
                }
            }
            outLines.add(replaced);
        }

        // Insert missing a=fmtp lines right after the corresponding a=rtpmap:<pt> opus/48000 line.
        for (String pt : opusPayloadTypes) {
            if (Boolean.TRUE.equals(updatedFmtp.get(pt))) {
                continue;
            }
            String rtpmapPrefix = "a=rtpmap:" + pt + " ";
            for (int i = 0; i < outLines.size(); i++) {
                if (outLines.get(i).startsWith(rtpmapPrefix)) {
                    outLines.add(i + 1, "a=fmtp:" + pt + " " + mergeOpusFmtpParams(""));
                    break;
                }
            }
        }

        StringBuilder joined = new StringBuilder(sdp.length() + 64);
        for (int i = 0; i < outLines.size(); i++) {
            if (i > 0) {
                joined.append(lineSep);
            }
            joined.append(outLines.get(i));
        }
        return joined.toString();
    }

    private static String mergeOpusFmtpParams(String existing) {
        List<String> kept = new ArrayList<>();
        if (existing != null && !existing.trim().isEmpty()) {
            String[] parts = existing.split(";");
            for (String rawPart : parts) {
                String part = rawPart.trim();
                if (part.isEmpty()) {
                    continue;
                }
                int eq = part.indexOf('=');
                String key = eq > 0 ? part.substring(0, eq).trim().toLowerCase(Locale.US) : part.toLowerCase(Locale.US);
                if (!"useinbandfec".equals(key) && !"usedtx".equals(key) && !"minptime".equals(key)
                        && !"stereo".equals(key) && !"sprop-stereo".equals(key) && !"maxaveragebitrate".equals(key)) {
                    kept.add(part);
                }
            }
        }
        kept.add("minptime=10");
        kept.add("useinbandfec=1");
        kept.add("usedtx=0");
        kept.add("stereo=0");
        kept.add("sprop-stereo=0");
        kept.add("maxaveragebitrate=64000");

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < kept.size(); i++) {
            if (i > 0) {
                sb.append(';');
            }
            sb.append(kept.get(i));
        }
        return sb.toString();
    }

    public static HostSignal parseHostSignal(String json) {
        if (json == null || json.isEmpty() || json.length() > MAX_SIGNAL_BYTES) {
            return null;
        }
        JsonScanner scanner = new JsonScanner(json);
        Map<String, String> fields = scanner.parseTopLevelObject();
        if (fields == null) {
            return null;
        }

        Integer v = parseInt(fields.get("v"));
        Integer sid = parseInt(fields.get("sid"));
        String type = unescapeNullable(fields.get("type"));
        if (v == null || v != PROTOCOL_VERSION || sid == null || sid <= 0 || type == null || type.isEmpty()) {
            return null;
        }

        if ("answer".equals(type)) {
            String sdp = unescapeNullable(fields.get("sdp"));
            if (sdp == null || sdp.isEmpty()) {
                return null;
            }
            return new HostSignal(v, sid, type, sdp, null, 0, null, null, null, null);
        }
        if ("candidate".equals(type)) {
            String candidate = unescapeNullable(fields.get("candidate"));
            Integer mline = parseInt(fields.get("mline"));
            if (candidate == null || candidate.isEmpty() || mline == null || mline < 0) {
                return null;
            }
            String mid = unescapeNullable(fields.get("mid"));
            return new HostSignal(v, sid, type, null, mid != null ? mid : "", mline, candidate, null, null, null);
        }
        if ("state".equals(type)) {
            String state = unescapeNullable(fields.get("state"));
            if (state == null || state.isEmpty()) {
                return null;
            }
            String reason = unescapeNullable(fields.get("reason"));
            return new HostSignal(v, sid, type, null, null, 0, null, state, reason != null ? reason : "", null);
        }
        if ("stats".equals(type)) {
            String rawStats = fields.get("stats");
            if (rawStats == null || rawStats.isEmpty()) {
                rawStats = "{}";
            }
            return new HostSignal(v, sid, type, null, null, 0, null, null, null, rawStats);
        }
        return null;
    }

    private static void appendEscaped(StringBuilder sb, String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                case '\b':
                    sb.append("\\b");
                    break;
                case '\f':
                    sb.append("\\f");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format(Locale.US, "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                    break;
            }
        }
    }

    private static Integer parseInt(String token) {
        if (token == null || token.isEmpty()) {
            return null;
        }
        try {
            return Integer.parseInt(token.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String unescapeNullable(String rawToken) {
        if (rawToken == null || rawToken.length() < 2 || rawToken.charAt(0) != '"' || rawToken.charAt(rawToken.length() - 1) != '"') {
            return null;
        }
        StringBuilder sb = new StringBuilder(rawToken.length() - 2);
        for (int i = 1; i < rawToken.length() - 1; i++) {
            char c = rawToken.charAt(i);
            if (c != '\\') {
                sb.append(c);
                continue;
            }
            if (i + 1 >= rawToken.length() - 1) {
                return null;
            }
            char next = rawToken.charAt(++i);
            switch (next) {
                case '"':
                case '\\':
                case '/':
                    sb.append(next);
                    break;
                case 'b':
                    sb.append('\b');
                    break;
                case 'f':
                    sb.append('\f');
                    break;
                case 'n':
                    sb.append('\n');
                    break;
                case 'r':
                    sb.append('\r');
                    break;
                case 't':
                    sb.append('\t');
                    break;
                case 'u':
                    if (i + 4 >= rawToken.length() - 1) {
                        return null;
                    }
                    try {
                        int code = Integer.parseInt(rawToken.substring(i + 1, i + 5), 16);
                        sb.append((char) code);
                        i += 4;
                    } catch (NumberFormatException e) {
                        return null;
                    }
                    break;
                default:
                    sb.append(next);
                    break;
            }
        }
        return sb.toString();
    }

    /** Minimal RFC 8259 scanner capturing top-level key -> raw value token (string/number/object/bool). */
    private static final class JsonScanner {
        private final String s;
        private int pos;

        JsonScanner(String s) {
            this.s = s;
        }

        Map<String, String> parseTopLevelObject() {
            skipWs();
            if (pos >= s.length() || s.charAt(pos) != '{') {
                return null;
            }
            pos++;
            Map<String, String> map = new HashMap<>();
            skipWs();
            if (pos < s.length() && s.charAt(pos) == '}') {
                pos++;
                skipWs();
                return pos == s.length() ? map : null;
            }
            while (pos < s.length()) {
                skipWs();
                String keyToken = readStringToken();
                String key = unescapeNullable(keyToken);
                if (key == null) {
                    return null;
                }
                skipWs();
                if (pos >= s.length() || s.charAt(pos) != ':') {
                    return null;
                }
                pos++;
                skipWs();
                String valToken = readValueToken();
                if (valToken == null) {
                    return null;
                }
                map.put(key, valToken);
                skipWs();
                if (pos >= s.length()) {
                    return null;
                }
                char sep = s.charAt(pos++);
                if (sep == '}') {
                    skipWs();
                    return pos == s.length() ? map : null;
                }
                if (sep != ',') {
                    return null;
                }
            }
            return null;
        }

        private void skipWs() {
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                    pos++;
                } else {
                    break;
                }
            }
        }

        private String readStringToken() {
            if (pos >= s.length() || s.charAt(pos) != '"') {
                return null;
            }
            int start = pos++;
            while (pos < s.length()) {
                char c = s.charAt(pos++);
                if (c == '\\') {
                    if (pos >= s.length()) {
                        return null;
                    }
                    pos++;
                } else if (c == '"') {
                    return s.substring(start, pos);
                }
            }
            return null;
        }

        private String readValueToken() {
            if (pos >= s.length()) {
                return null;
            }
            char c = s.charAt(pos);
            if (c == '"') {
                return readStringToken();
            }
            if (c == '{' || c == '[') {
                int start = pos;
                char open = c;
                char close = c == '{' ? '}' : ']';
                int depth = 0;
                while (pos < s.length()) {
                    char ch = s.charAt(pos);
                    if (ch == '"') {
                        if (readStringToken() == null) {
                            return null;
                        }
                        continue;
                    }
                    if (ch == open) {
                        depth++;
                    } else if (ch == close) {
                        depth--;
                        if (depth == 0) {
                            pos++;
                            return s.substring(start, pos);
                        }
                    }
                    pos++;
                }
                return null;
            }
            int start = pos;
            while (pos < s.length()) {
                char ch = s.charAt(pos);
                if (ch == ',' || ch == '}' || ch == ']' || ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n') {
                    break;
                }
                pos++;
            }
            return pos > start ? s.substring(start, pos) : null;
        }
    }
}
