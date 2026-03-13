package qqbot.sdk.utils;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * 音频转换主类：SILK/WAV 互转、TTS、时长格式化、TTS 配置解析。
 * 将原来的 AudioConvert 接口、AudioConvertImpl、AudioConvertUtil 合并在一起，便于使用。
 */
public class AudioConvert {

    private static final List<String> AUDIO_EXT = List.of(".silk", ".slk", ".amr", ".wav", ".mp3", ".ogg", ".opus", ".aac", ".flac", ".m4a", ".wma", ".pcm");

    /**
     * QQ Bot API 原生支持的直传格式（无需转 SILK）
     */
    private static final List<String> DEFAULT_DIRECT_UPLOAD = List.of(".wav", ".mp3", ".silk");

    private static final int TTS_SAMPLE_RATE = 24000;
    private static final long WAIT_FOR_FILE_TIMEOUT_MS = 120_000;
    private static final long WAIT_FOR_FILE_POLL_MS = 500;

    /**
     * 将语音时长格式化为可读字符串。
     *
     * @param durationMs 毫秒
     * @return 例如 "30秒"、"1分30秒" 或 "2分钟"
     */
    public static String formatDuration(long durationMs) {
        long seconds = Math.round((double) durationMs / 1000);
        if (seconds < 60) {
            return seconds + "秒";
        }
        long minutes = seconds / 60;
        long remainSeconds = seconds % 60;
        return remainSeconds > 0 ? (minutes + "分" + remainSeconds + "秒") : (minutes + "分钟");
    }

    /**
     * 从配置 Map 解析 TTS（文字转语音）配置。优先使用 channels.qqbot.tts，回退到 messages.tts。
     *
     * @param cfg 全局配置（可含 channels.qqbot.tts、messages.tts、models.providers）
     * @return 解析出的 TTSConfig，无有效配置返回 null
     */
    @SuppressWarnings("unchecked")
    public static TTSConfig resolveTTSConfig(Map<String, Object> cfg) {
        if (cfg == null) return null;

        Map<String, Object> channels = getMap(cfg, "channels");
        Map<String, Object> qqbot = channels != null ? getMap(channels, "qqbot") : null;
        Map<String, Object> channelTts = qqbot != null ? getMap(qqbot, "tts") : null;
        if (channelTts != null && !Boolean.FALSE.equals(channelTts.get("enabled"))) {
            String providerId = getStr(channelTts, "provider");
            if (providerId == null || providerId.isEmpty()) providerId = "openai";
            Map<String, Object> providers = getMap(getMap(cfg, "models"), "providers");
            Map<String, Object> providerCfg = providers != null ? getMap(providers, providerId) : null;
            TTSConfig result = resolveTTSFromBlock(channelTts, providerCfg);
            if (result != null) return result;
        }

        Map<String, Object> messages = getMap(cfg, "messages");
        Map<String, Object> msgTts = messages != null ? getMap(messages, "tts") : null;
        if (msgTts != null && !"disabled".equals(getStr(msgTts, "auto"))) {
            String providerId = getStr(msgTts, "provider");
            if (providerId == null || providerId.isEmpty()) providerId = "openai";
            Map<String, Object> providerBlock = getMap(msgTts, providerId);
            Map<String, Object> providers = getMap(getMap(cfg, "models"), "providers");
            Map<String, Object> providerCfg = providers != null ? getMap(providers, providerId) : null;
            return resolveTTSFromBlock(providerBlock != null ? providerBlock : new HashMap<>(), providerCfg);
        }

        return null;
    }

    /**
     * 从配置 Map 解析 STT（语音转文字）配置。
     * <p>
     * 优先读取 channels.qqbot.stt，其次尝试 tools.media.audio.models[0]，最后结合 models.providers 补全 baseUrl/apiKey。
     *
     * @param cfg 全局配置
     * @return 解析出的 STTConfig，无有效配置返回 null
     */
    @SuppressWarnings("unchecked")
    public static STTConfig resolveSTTConfig(Map<String, Object> cfg) {
        if (cfg == null) return null;
        Map<String, Object> channels = getMap(cfg, "channels");
        Map<String, Object> qqbot = channels != null ? getMap(channels, "qqbot") : null;
        Map<String, Object> channelStt = qqbot != null ? getMap(qqbot, "stt") : null;
        if (channelStt != null && !Boolean.FALSE.equals(channelStt.get("enabled"))) {
            String providerId = getStr(channelStt, "provider");
            if (providerId == null || providerId.isEmpty()) providerId = "openai";
            Map<String, Object> providers = getMap(getMap(cfg, "models"), "providers");
            Map<String, Object> providerCfg = providers != null ? getMap(providers, providerId) : null;
            String baseUrl = getStr(channelStt, "baseUrl");
            if (baseUrl == null || baseUrl.isEmpty()) baseUrl = getStr(providerCfg, "baseUrl");
            String apiKey = getStr(channelStt, "apiKey");
            if (apiKey == null || apiKey.isEmpty()) apiKey = getStr(providerCfg, "apiKey");
            String model = getStr(channelStt, "model");
            if (model == null || model.isEmpty()) model = "whisper-1";
            if (baseUrl != null && !baseUrl.isEmpty() && apiKey != null && !apiKey.isEmpty()) {
                STTConfig out = new STTConfig();
                out.setBaseUrl(baseUrl.replaceAll("/+$", ""));
                out.setApiKey(apiKey);
                out.setModel(model);
                return out;
            }
        }
        Map<String, Object> tools = getMap(cfg, "tools");
        Map<String, Object> media = tools != null ? getMap(tools, "media") : null;
        Map<String, Object> audio = media != null ? getMap(media, "audio") : null;
        List<?> models = audio != null ? (List<?>) audio.get("models") : null;
        if (models != null && !models.isEmpty()) {
            Object first = models.get(0);
            Map<String, Object> entry = first instanceof Map ? (Map<String, Object>) first : null;
            if (entry != null) {
                String providerId = getStr(entry, "provider");
                if (providerId == null || providerId.isEmpty()) providerId = "openai";
                Map<String, Object> providers = getMap(getMap(cfg, "models"), "providers");
                Map<String, Object> providerCfg = providers != null ? getMap(providers, providerId) : null;
                String baseUrl = getStr(entry, "baseUrl");
                if (baseUrl == null || baseUrl.isEmpty()) baseUrl = getStr(providerCfg, "baseUrl");
                String apiKey = getStr(entry, "apiKey");
                if (apiKey == null || apiKey.isEmpty()) apiKey = getStr(providerCfg, "apiKey");
                String model = getStr(entry, "model");
                if (model == null || model.isEmpty()) model = "whisper-1";
                if (baseUrl != null && !baseUrl.isEmpty() && apiKey != null && !apiKey.isEmpty()) {
                    STTConfig out = new STTConfig();
                    out.setBaseUrl(baseUrl.replaceAll("/+$", ""));
                    out.setApiKey(apiKey);
                    out.setModel(model);
                    return out;
                }
            }
        }
        return null;
    }

    /**
     * 调用 OpenAI 兼容的 /audio/transcriptions 接口做语音转文字。
     *
     * @param audioPath 本地 WAV/MP3 等音频文件路径
     * @param cfg       全局配置（用于 resolveSTTConfig）
     * @return 转写文本，失败或未配置返回 null
     */
    public static String transcribeAudio(String audioPath, Map<String, Object> cfg) {
        STTConfig stt = resolveSTTConfig(cfg);
        if (stt == null || audioPath == null || !Files.exists(Paths.get(audioPath))) return null;
        Path path = Paths.get(audioPath);
        String fileName = path.getFileName() != null ? Platform.sanitizeFileName(path.getFileName().toString()) : "audio.wav";
        String mime = fileName.endsWith(".wav") ? "audio/wav"
                : fileName.endsWith(".mp3") ? "audio/mpeg"
                : fileName.endsWith(".ogg") ? "audio/ogg"
                : "application/octet-stream";
        byte[] fileBytes;
        try {
            fileBytes = Files.readAllBytes(path);
        } catch (Exception e) {
            return null;
        }
        String boundary = "----FormBoundary" + System.currentTimeMillis();
        java.io.ByteArrayOutputStream body = new java.io.ByteArrayOutputStream();
        try {
            body.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            body.write(("Content-Disposition: form-data; name=\"file\"; filename=\"" + fileName + "\"\r\n").getBytes(StandardCharsets.UTF_8));
            body.write(("Content-Type: " + mime + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            body.write(fileBytes);
            body.write(("\r\n--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            body.write(("Content-Disposition: form-data; name=\"model\"\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            body.write((stt.getModel() != null ? stt.getModel() : "whisper-1").getBytes(StandardCharsets.UTF_8));
            body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
        String url = stt.getBaseUrl() + "/audio/transcriptions";
        try {
            HttpRequest.Builder req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(120))
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .header("Authorization", "Bearer " + stt.getApiKey())
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()));
            try (HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30)).build()) {
                HttpResponse<String> resp = client.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (resp.statusCode() != 200)
                    throw new RuntimeException("STT HTTP " + resp.statusCode() + ": " + (resp.body() != null ? resp.body().substring(0, Math.min(300, resp.body().length())) : ""));
                com.fasterxml.jackson.databind.JsonNode node = new com.fasterxml.jackson.databind.ObjectMapper().readTree(resp.body());
                if (node != null && node.has("text")) return node.get("text").asText().trim();
                return null;
            }
        } catch (Exception e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> getMap(Map<String, ?> m, String key) {
        if (m == null) return null;
        Object v = m.get(key);
        return v instanceof Map ? (Map<String, Object>) v : null;
    }

    private static String getStr(Map<String, ?> m, String key) {
        if (m == null) return null;
        Object v = m.get(key);
        return v != null ? v.toString() : null;
    }

    private static TTSConfig resolveTTSFromBlock(Map<String, Object> block, Map<String, Object> providerCfg) {
        String baseUrl = getStr(block, "baseUrl");
        if (baseUrl == null || baseUrl.isEmpty()) baseUrl = getStr(providerCfg, "baseUrl");
        String apiKey = getStr(block, "apiKey");
        if (apiKey == null || apiKey.isEmpty()) apiKey = getStr(providerCfg, "apiKey");
        if (baseUrl == null || baseUrl.isEmpty() || apiKey == null || apiKey.isEmpty()) return null;

        String model = getStr(block, "model");
        if (model == null || model.isEmpty()) model = "tts-1";
        String voice = getStr(block, "voice");
        if (voice == null || voice.isEmpty()) voice = "alloy";

        String authStyle = "bearer";
        if ("api-key".equals(getStr(block, "authStyle")) || "api-key".equals(getStr(providerCfg, "authStyle"))) {
            authStyle = "api-key";
        }

        Map<String, String> queryParams = new HashMap<>();
        Map<String, Object> pq = getMap(providerCfg, "queryParams");
        if (pq != null) for (Map.Entry<String, Object> e : pq.entrySet())
            queryParams.put(e.getKey(), e.getValue() != null ? e.getValue().toString() : "");
        Map<String, ?> bq = getMap(block, "queryParams");
        if (bq != null) for (Map.Entry<String, ?> e : bq.entrySet())
            queryParams.put(e.getKey(), e.getValue() != null ? e.getValue().toString() : "");

        Object speedObj = block.get("speed");
        Double speed = null;
        if (speedObj instanceof Number) speed = ((Number) speedObj).doubleValue();

        TTSConfig out = new TTSConfig();
        out.setBaseUrl(baseUrl.replaceAll("/+$", ""));
        out.setApiKey(apiKey);
        out.setModel(model);
        out.setVoice(voice);
        out.setAuthStyle(authStyle);
        if (!queryParams.isEmpty()) out.setQueryParams(queryParams);
        if (speed != null) out.setSpeed(speed);
        return out;
    }

    /**
     * SILK/AMR 转 WAV
     *
     * @return 转换后 wav 路径与时长，失败返回 null
     */
    public SilkToWavResult convertSilkToWav(String inputPath, String outputDir) {
        if (inputPath == null || !Files.exists(Paths.get(inputPath))) return null;
        String ffmpeg = Platform.detectFfmpeg();
        if (ffmpeg == null) return null;
        Path input = Paths.get(inputPath);
        Path outDir = outputDir != null ? Paths.get(outputDir) : input.getParent();
        if (outDir == null) outDir = Paths.get(Platform.getTempDir());
        try {
            Files.createDirectories(outDir);
        } catch (Exception ignored) {
        }
        String baseName = baseNameWithoutExt(input);
        Path wavPath = outDir.resolve(baseName + ".wav");
        try {
            ProcessBuilder pb = new ProcessBuilder(
                    ffmpeg, "-y", "-i", input.toAbsolutePath().toString(),
                    "-ar", "24000", "-ac", "1", "-f", "wav",
                    "-v", "error",
                    wavPath.toAbsolutePath().toString()
            );
            Process p = pb.start();
            boolean ok = p.waitFor(30, TimeUnit.SECONDS) && p.exitValue() == 0;
            p.destroyForcibly();
            if (!ok) return null;
            long size = Files.size(wavPath);
            double duration = size > 44 ? (size - 44) / (2.0 * 24000) : 0;
            return new SilkToWavResult(wavPath.toString(), duration);
        } catch (Exception e) {
            try {
                Files.deleteIfExists(wavPath);
            } catch (Exception ignored) {
            }
            return null;
        }
    }

    /**
     * 是否为语音附件（根据 content_type 或扩展名）
     */
    public boolean isVoiceAttachment(String contentType, String filename) {
        if (contentType != null) {
            if ("voice".equals(contentType) || contentType.toLowerCase(Locale.ROOT).startsWith("audio/")) return true;
        }
        if (filename != null) {
            String ext = ext(filename).toLowerCase(Locale.ROOT);
            return ".amr".equals(ext) || ".silk".equals(ext) || ".slk".equals(ext) || ".slac".equals(ext);
        }
        return false;
    }

    /**
     * 将音频文件转为 SILK Base64（QQ 语音要求）
     */
    public String audioFileToSilkBase64(String filePath, List<String> directFormats) {
        if (filePath == null || !Files.exists(Paths.get(filePath))) return null;
        Path path = Paths.get(filePath);
        byte[] buf;
        try {
            buf = Files.readAllBytes(path);
        } catch (Exception e) {
            return null;
        }
        if (buf.length == 0) return null;

        List<String> uploadFormats = directFormats != null && !directFormats.isEmpty()
                ? normalizeFormats(directFormats) : DEFAULT_DIRECT_UPLOAD;
        String ext = ext(filePath).toLowerCase(Locale.ROOT);

        if (uploadFormats.contains(ext)) {
            return Base64.getEncoder().encodeToString(buf);
        }

        if (".slk".equals(ext) || ".slac".equals(ext)) {
            return Base64.getEncoder().encodeToString(buf);
        }

        String ffmpeg = Platform.detectFfmpeg();
        if (ffmpeg == null) return null;
        byte[] pcm = ffmpegToPCM(ffmpeg, path.toString(), TTS_SAMPLE_RATE);
        if (pcm == null || pcm.length == 0) return null;
        SilkResult silk = pcmToSilk(pcm, TTS_SAMPLE_RATE);
        if (silk == null) return null;
        return Base64.getEncoder().encodeToString(silk.getSilkBuffer());
    }

    /**
     * 等待文件就绪（轮询直到文件存在且大小连续两次不变），返回文件大小
     *
     * @param filePath 文件路径
     * @return 文件大小（字节），超时或未就绪返回 0
     */
    public long waitForFile(String filePath) {
        return waitForFile(filePath, WAIT_FOR_FILE_TIMEOUT_MS, WAIT_FOR_FILE_POLL_MS);
    }

    public long waitForFile(String filePath, long timeoutMs, long pollMs) {
        if (filePath == null) return 0;
        long start = System.currentTimeMillis();
        long lastSize = -1;
        int stableCount = 0;
        while (System.currentTimeMillis() - start < timeoutMs) {
            try {
                Path p = Paths.get(filePath);
                if (Files.exists(p)) {
                    long size = Files.size(p);
                    if (size > 0) {
                        if (size == lastSize) {
                            stableCount++;
                            if (stableCount >= 2) return size;
                        } else {
                            stableCount = 0;
                        }
                        lastSize = size;
                    }
                }
            } catch (Exception ignored) {
            }
            try {
                TimeUnit.MILLISECONDS.sleep(pollMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return 0;
            }
        }
        try {
            Path p = Paths.get(filePath);
            if (Files.exists(p)) {
                long size = Files.size(p);
                if (size > 0) return size;
            }
        } catch (Exception ignored) {
        }
        return 0;
    }

    /**
     * 是否为音频文件（扩展名）
     */
    public boolean isAudioFile(String filePath) {
        if (filePath == null) return false;
        String ext = ext(filePath).toLowerCase(Locale.ROOT);
        return AUDIO_EXT.contains(ext);
    }

    /**
     * TTS 文本转 PCM。需 HTTP TTS API（如 OpenAI / Azure）。
     *
     * @return PCM 数据与采样率，不支持时返回 null
     */
    public PCMResult textToSpeechPCM(String text, TTSConfig ttsCfg) {
        if (text == null || ttsCfg == null || ttsCfg.getBaseUrl() == null || ttsCfg.getApiKey() == null) return null;
        String url = buildTTSUrl(ttsCfg);
        Map<String, String> headers = buildTTSHeaders(ttsCfg);

        try {
            byte[] pcm = requestTTS(ttsCfg, url, headers, text, "pcm", TTS_SAMPLE_RATE, ttsCfg.getSpeed());
            if (pcm != null && pcm.length > 0) return new PCMResult(pcm, TTS_SAMPLE_RATE);

            byte[] mp3 = requestTTS(ttsCfg, url, headers, text, "mp3", null, ttsCfg.getSpeed());
            if (mp3 != null && mp3.length > 0) {
                String ffmpeg = Platform.detectFfmpeg();
                if (ffmpeg != null) {
                    byte[] pcmFromMp3 = ffmpegMp3ToPCM(ffmpeg, mp3);
                    if (pcmFromMp3 != null) return new PCMResult(pcmFromMp3, TTS_SAMPLE_RATE);
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /**
     * PCM (s16le) 编码为 SILK。
     * 目前 Java SDK 未内置 SILK 编码实现，如需支持可通过 JNI 或外部进程接入。
     *
     * @return SILK 数据与时长，不支持时返回 null
     */
    public SilkResult pcmToSilk(byte[] pcmBuffer, int sampleRate) {
        return null;
    }

    /**
     * 文本转 SILK 文件并返回 Base64。链式调用 textToSpeechPCM + pcmToSilk。
     *
     * @return silkPath、silkBase64、duration，不支持时返回 null
     */
    public TextToSilkResult textToSilk(String text, TTSConfig ttsCfg, String outputDir) {
        PCMResult pcm = textToSpeechPCM(text, ttsCfg);
        if (pcm == null) return null;
        SilkResult silk = pcmToSilk(pcm.getPcmBuffer(), pcm.getSampleRate());
        if (silk == null) return null;
        Path dir = outputDir != null ? Paths.get(outputDir) : Paths.get(Platform.getTempDir());
        try {
            Files.createDirectories(dir);
            Path silkPath = dir.resolve("tts-" + System.currentTimeMillis() + ".silk");
            Files.write(silkPath, silk.getSilkBuffer());
            String b64 = Base64.getEncoder().encodeToString(silk.getSilkBuffer());
            return new TextToSilkResult(silkPath.toString(), b64, silk.getDuration());
        } catch (Exception e) {
            return null;
        }
    }

    private static String buildTTSUrl(TTSConfig ttsCfg) {
        String base = ttsCfg.getBaseUrl().replaceAll("/+$", "");
        String path = base + "/audio/speech";
        Map<String, String> q = ttsCfg.getQueryParams();
        if (q != null && !q.isEmpty()) {
            StringBuilder sb = new StringBuilder(path).append("?");
            q.forEach((k, v) -> {
                if (sb.length() > path.length() + 1) sb.append("&");
                sb.append(k).append("=").append(java.net.URLEncoder.encode(v != null ? v : "", StandardCharsets.UTF_8));
            });
            return sb.toString();
        }
        return path;
    }

    private static Map<String, String> buildTTSHeaders(TTSConfig ttsCfg) {
        Map<String, String> h = new java.util.HashMap<>();
        h.put("Content-Type", "application/json");
        if ("api-key".equals(ttsCfg.getAuthStyle())) {
            h.put("api-key", ttsCfg.getApiKey());
        } else {
            h.put("Authorization", "Bearer " + ttsCfg.getApiKey());
        }
        return h;
    }

    private static byte[] requestTTS(TTSConfig ttsCfg, String url, Map<String, String> headers, String text, String format, Integer sampleRate, Double speed) {
        try {
            java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
            body.put("model", ttsCfg.getModel() != null ? ttsCfg.getModel() : "tts-1");
            body.put("input", text);
            body.put("voice", ttsCfg.getVoice() != null ? ttsCfg.getVoice() : "alloy");
            body.put("response_format", format);
            if (sampleRate != null) body.put("sample_rate", sampleRate);
            if (speed != null) body.put("speed", speed);

            com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
            String json = om.writeValueAsString(body);

            HttpRequest.Builder req = java.net.http.HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(120))
                    .header("Content-Type", "application/json");
            for (Map.Entry<String, String> e : headers.entrySet()) {
                req.header(e.getKey(), e.getValue());
            }
            req.POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));

            try (HttpClient client = java.net.http.HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(30))
                    .build()) {

                HttpResponse<InputStream> resp = client.send(req.build(), HttpResponse.BodyHandlers.ofInputStream());

                if (resp.statusCode() != 200) return null;
                try (InputStream in = resp.body()) {
                    return readAll(in);
                }
            } catch (Exception e) {
                return null;
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) != -1) out.write(b, 0, n);
        return out.toByteArray();
    }

    private static byte[] ffmpegMp3ToPCM(String ffmpeg, byte[] mp3) {
        try {
            Path tmp = Files.createTempFile("tts", ".mp3");
            Files.write(tmp, mp3);
            try {
                return ffmpegToPCM(ffmpeg, tmp.toString(), AudioConvert.TTS_SAMPLE_RATE);
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] ffmpegToPCM(String ffmpeg, String inputPath, int sampleRate) {
        try {
            ProcessBuilder pb = new ProcessBuilder(
                    ffmpeg, "-i", inputPath,
                    "-f", "s16le", "-ar", String.valueOf(sampleRate), "-ac", "1",
                    "-v", "error", "pipe:1"
            );
            Process p = pb.start();
            try (InputStream in = p.getInputStream()) {
                byte[] out = readAll(in);
                p.waitFor(60, TimeUnit.SECONDS);
                p.destroyForcibly();
                return p.exitValue() == 0 ? out : null;
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static String baseNameWithoutExt(Path path) {
        String name = path.getFileName() != null ? path.getFileName().toString() : "output";
        int i = name.lastIndexOf('.');
        return i > 0 ? name.substring(0, i) : name;
    }

    private static String ext(String filePath) {
        if (filePath == null) return "";
        int i = filePath.lastIndexOf('.');
        if (i < 0 || i >= filePath.length() - 1) return "";
        return filePath.substring(i);
    }

    private static List<String> normalizeFormats(List<String> formats) {
        List<String> out = new ArrayList<>();
        for (String f : formats) {
            String lower = (f != null ? f : "").toLowerCase(Locale.ROOT).trim();
            if (lower.isEmpty()) continue;
            out.add(lower.startsWith(".") ? lower : "." + lower);
        }
        return out;
    }

    /**
     * SILK/AMR 转 WAV 的结果
     */
    public static class SilkToWavResult {
        private final String wavPath;
        private final double duration;

        public SilkToWavResult(String wavPath, double duration) {
            this.wavPath = wavPath;
            this.duration = duration;
        }

        public String getWavPath() {
            return wavPath;
        }

        public double getDuration() {
            return duration;
        }
    }

    /**
     * TTS 返回的 PCM 数据与采样率
     */
    public static class PCMResult {
        private final byte[] pcmBuffer;
        private final int sampleRate;

        public PCMResult(byte[] pcmBuffer, int sampleRate) {
            this.pcmBuffer = pcmBuffer;
            this.sampleRate = sampleRate;
        }

        public byte[] getPcmBuffer() {
            return pcmBuffer;
        }

        public int getSampleRate() {
            return sampleRate;
        }
    }

    /**
     * PCM 编码为 SILK 的返回
     */
    public static class SilkResult {
        private final byte[] silkBuffer;
        private final double duration;

        public SilkResult(byte[] silkBuffer, double duration) {
            this.silkBuffer = silkBuffer;
            this.duration = duration;
        }

        public byte[] getSilkBuffer() {
            return silkBuffer;
        }

        public double getDuration() {
            return duration;
        }
    }

    /**
     * 文本转 SILK 的完整返回
     */
    public static class TextToSilkResult {
        private final String silkPath;
        private final String silkBase64;
        private final double duration;

        public TextToSilkResult(String silkPath, String silkBase64, double duration) {
            this.silkPath = silkPath;
            this.silkBase64 = silkBase64;
            this.duration = duration;
        }

        public String getSilkPath() {
            return silkPath;
        }

        public String getSilkBase64() {
            return silkBase64;
        }

        public double getDuration() {
            return duration;
        }
    }

    /**
     * TTS（文字转语音）配置。
     * 支持 OpenAI 标准与 Azure OpenAI（api-key header）两种认证方式。
     */
    public static class TTSConfig {
        private String baseUrl;
        private String apiKey;
        private String model;
        private String voice;
        /**
         * bearer 或 api-key
         */
        private String authStyle;
        private Map<String, String> queryParams;
        private Double speed;

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }

        public String getVoice() {
            return voice;
        }

        public void setVoice(String voice) {
            this.voice = voice;
        }

        public String getAuthStyle() {
            return authStyle;
        }

        public void setAuthStyle(String authStyle) {
            this.authStyle = authStyle;
        }

        public Map<String, String> getQueryParams() {
            return queryParams;
        }

        public void setQueryParams(Map<String, String> queryParams) {
            this.queryParams = queryParams;
        }

        public Double getSpeed() {
            return speed;
        }

        public void setSpeed(Double speed) {
            this.speed = speed;
        }
    }

    /**
     * STT（语音转文字）配置。支持 OpenAI 兼容的 /audio/transcriptions 接口。
     */
    public static class STTConfig {
        private String baseUrl;
        private String apiKey;
        private String model;

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }
    }

}
