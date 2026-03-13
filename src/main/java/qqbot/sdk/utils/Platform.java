package qqbot.sdk.utils;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 跨平台兼容工具：主目录、临时目录、路径展开与规范化、文件名 UTF-8 规范化、
 * 本地路径判断、ffmpeg 检测、启动诊断报告。
 */
public class Platform {

    private static volatile String ffmpegPathCache = null;
    private static final Object ffmpegLock = new Object();
    /**
     * undefined = 未检测, null = 不可用, 非空 = 可用路径
     */
    private static volatile Boolean silkWasmAvailable = null;

    /**
     * 返回当前运行平台标识。
     *
     * @return "darwin" / "linux" / "win32" / "other"
     */
    public static String getPlatform() {
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("mac")) return "darwin";
        if (os.contains("linux")) return "linux";
        if (os.contains("win")) return "win32";
        return "other";
    }

    public static boolean isWindows() {
        return "win32".equals(getPlatform());
    }

    /**
     * 获取数据目录（默认 .qqbot-sdk 下子路径），并创建目录
     * 目录名为 .qqbot-sdk，与 OpenClaw 数据目录独立
     */
    public static String getDataDir(String... subPaths) {
        Path base = Paths.get(getHomeDir(), ".qqbot-sdk");
        for (String s : subPaths) base = base.resolve(s);
        try {
            Files.createDirectories(base);
        } catch (Exception ignored) {
        }
        return base.toString();
    }

    /**
     * 安全获取用户主目录
     */
    public static String getHomeDir() {
        String home = System.getProperty("user.home");
        if (home != null && !home.isEmpty()) return home;
        String envHome = System.getenv("HOME");
        if (envHome != null && !envHome.isEmpty()) return envHome;
        envHome = System.getenv("USERPROFILE");
        if (envHome != null && !envHome.isEmpty()) return envHome;
        return System.getProperty("java.io.tmpdir", "/tmp");
    }

    /**
     * 获取系统临时目录
     */
    public static String getTempDir() {
        return System.getProperty("java.io.tmpdir", "/tmp");
    }

    /**
     * 展开路径中的波浪线（~）为用户主目录
     */
    public static String expandTilde(String p) {
        if (p == null || p.isEmpty()) return p;
        if ("~".equals(p)) return getHomeDir();
        if (p.startsWith("~/") || p.startsWith("~\\")) {
            return getHomeDir() + p.substring(2).replace('\\', '/');
        }
        return p;
    }

    /**
     * 对路径进行完整的规范化处理：展开波浪线 + 去除首尾空白
     */
    public static String normalizePath(String p) {
        return expandTilde(p != null ? p.trim() : "");
    }

    /**
     * 规范化文件名为 QQ Bot API 要求的 UTF-8 编码格式
     * Unicode NFC 规范化，去除控制字符，可选的 URI 解码
     */
    public static String sanitizeFileName(String name) {
        if (name == null || name.isEmpty()) return name;
        String result = name.trim();
        if (result.contains("%")) {
            try {
                result = URLDecoder.decode(result, StandardCharsets.UTF_8.name());
            } catch (UnsupportedEncodingException | IllegalArgumentException ignored) {
            }
        }
        result = Normalizer.normalize(result, Normalizer.Form.NFC);
        result = result.replaceAll("[\\x00-\\x1F\\x7F]", "");
        return result;
    }

    /**
     * 判断字符串是否为本地文件路径（非 URL）
     */
    public static boolean isLocalPath(String p) {
        if (p == null || p.isEmpty()) return false;
        if ("~".equals(p) || p.startsWith("~/") || p.startsWith("~\\")) return true;
        if (p.startsWith("/")) return true;
        if (p.matches("^[a-zA-Z]:[\\\\/].*")) return true;
        if (p.startsWith("\\\\")) return true;
        if (p.startsWith("./") || p.startsWith("../")) return true;
        if (p.startsWith(".\\") || p.startsWith("..\\")) return true;
        return false;
    }

    /**
     * 判断 markdown 中提取的路径是否像本地路径
     */
    public static boolean looksLikeLocalPath(String p) {
        if (isLocalPath(p)) return true;
        return p != null && p.matches("^(?i)(?:Users|home|tmp|var|private|[A-Z]:).*");
    }

    // ---------- ffmpeg 检测 ----------

    /**
     * 测试可执行文件是否能正常运行
     */
    private static boolean testExecutable(String cmd, String... args) {
        try {
            List<String> command = new ArrayList<>();
            command.add(cmd);
            if (args != null) command.addAll(Arrays.asList(args));
            ProcessBuilder pb = new ProcessBuilder(command);
            pb.redirectErrorStream(true);
            Process proc = pb.start();
            boolean ok = proc.waitFor(5, TimeUnit.SECONDS) && proc.exitValue() == 0;
            proc.destroyForcibly();
            return ok;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 检测 ffmpeg 是否可用，返回可执行路径。支持环境变量 FFMPEG_PATH；否则检测 PATH 及常见安装位置。
     *
     * @return ffmpeg 可执行路径，不可用返回 null
     */
    public static String detectFfmpeg() {
        synchronized (ffmpegLock) {
            if (ffmpegPathCache != null) return ffmpegPathCache;
        }
        String result = doDetectFfmpeg();
        synchronized (ffmpegLock) {
            ffmpegPathCache = result;
        }
        return result;
    }

    private static String doDetectFfmpeg() {
        String envPath = System.getenv("FFMPEG_PATH");
        if (envPath != null && !envPath.isEmpty()) {
            if (testExecutable(envPath, "-version")) {
                return envPath;
            }
        }
        String cmd = isWindows() ? "ffmpeg.exe" : "ffmpeg";
        if (testExecutable(cmd, "-version")) {
            return cmd;
        }
        String[] commonPaths = isWindows()
                ? new String[]{
                "C:\\ffmpeg\\bin\\ffmpeg.exe",
                Paths.get(System.getenv("LOCALAPPDATA") != null ? System.getenv("LOCALAPPDATA") : "", "Programs", "ffmpeg", "bin", "ffmpeg.exe").toString(),
                Paths.get(System.getenv("ProgramFiles") != null ? System.getenv("ProgramFiles") : "C:\\Program Files", "ffmpeg", "bin", "ffmpeg.exe").toString(),
        }
                : new String[]{
                "/usr/local/bin/ffmpeg",
                "/opt/homebrew/bin/ffmpeg",
                "/usr/bin/ffmpeg",
                "/snap/bin/ffmpeg",
        };
        for (String p : commonPaths) {
            if (p != null && !p.isEmpty() && Files.exists(Paths.get(p))) {
                if (testExecutable(p, "-version")) {
                    return p;
                }
            }
        }
        return null;
    }

    /**
     * 重置 ffmpeg 缓存（用于测试或环境变更后重新检测）
     */
    public static void resetFfmpegCache() {
        synchronized (ffmpegLock) {
            ffmpegPathCache = null;
        }
        silkWasmAvailable = null;
    }

    /**
     * 检测 silk-wasm 是否可用。Java 无 WASM 运行时，始终返回 false。
     */
    public static boolean checkSilkWasmAvailable() {
        if (silkWasmAvailable != null) return silkWasmAvailable;
        silkWasmAvailable = false;
        return false;
    }

    // ---------- 启动诊断 ----------

    /**
     * 启动环境诊断报告
     */
    public static class DiagnosticReport {
        private String platform;
        private String arch;
        private String javaVersion;
        private String homeDir;
        private String tempDir;
        private String dataDir;
        private String ffmpeg;
        private boolean silkWasm;
        private List<String> warnings;

        public String getPlatform() {
            return platform;
        }

        public void setPlatform(String platform) {
            this.platform = platform;
        }

        public String getArch() {
            return arch;
        }

        public void setArch(String arch) {
            this.arch = arch;
        }

        public String getJavaVersion() {
            return javaVersion;
        }

        public void setJavaVersion(String javaVersion) {
            this.javaVersion = javaVersion;
        }

        public String getHomeDir() {
            return homeDir;
        }

        public void setHomeDir(String homeDir) {
            this.homeDir = homeDir;
        }

        public String getTempDir() {
            return tempDir;
        }

        public void setTempDir(String tempDir) {
            this.tempDir = tempDir;
        }

        public String getDataDir() {
            return dataDir;
        }

        public void setDataDir(String dataDir) {
            this.dataDir = dataDir;
        }

        public String getFfmpeg() {
            return ffmpeg;
        }

        public void setFfmpeg(String ffmpeg) {
            this.ffmpeg = ffmpeg;
        }

        public boolean isSilkWasm() {
            return silkWasm;
        }

        public void setSilkWasm(boolean silkWasm) {
            this.silkWasm = silkWasm;
        }

        public List<String> getWarnings() {
            return warnings;
        }

        public void setWarnings(List<String> warnings) {
            this.warnings = warnings;
        }
    }

    /**
     * 运行启动诊断，返回环境报告。检测 ffmpeg、数据目录可写性等，并收集警告信息。
     */
    public static DiagnosticReport runDiagnostics() {
        List<String> warnings = new ArrayList<>();
        String platform = getPlatform() + " (" + System.getProperty("os.name", "") + ")";
        String arch = System.getProperty("os.arch", "");
        String javaVersion = System.getProperty("java.version", "");
        String homeDir = getHomeDir();
        String tempDir = getTempDir();
        String dataDir = getDataDir();

        String ffmpegPath = detectFfmpeg();
        if (ffmpegPath == null) {
            warnings.add(isWindows()
                    ? "ffmpeg 未安装。语音/视频格式转换将受限。安装方式: choco install ffmpeg 或 scoop install ffmpeg 或从 https://ffmpeg.org 下载"
                    : "darwin".equals(getPlatform())
                    ? "ffmpeg 未安装。语音/视频格式转换将受限。安装方式: brew install ffmpeg"
                    : "ffmpeg 未安装。语音/视频格式转换将受限。安装方式: sudo apt install ffmpeg 或 sudo yum install ffmpeg");
        }

        boolean silkWasm = checkSilkWasmAvailable();
        if (!silkWasm) {
            warnings.add("silk-wasm 不可用（Java 无 WASM）。QQ 语音收发需依赖 ffmpeg 或外部 SILK 转换工具。");
        }

        try {
            Path testFile = Paths.get(dataDir, ".write-test");
            Files.write(testFile, "test".getBytes(StandardCharsets.UTF_8));
            Files.deleteIfExists(testFile);
        } catch (Exception e) {
            warnings.add("数据目录不可写: " + dataDir + "。请检查权限");
        }

        if (isWindows() && homeDir != null) {
            if (homeDir.matches(".*[\\u4e00-\\u9fa5].*") || homeDir.contains(" ")) {
                warnings.add("用户目录包含中文或空格: " + homeDir + "。某些工具可能无法正常工作，建议设置 QQBOT_DATA_DIR 环境变量指定纯英文路径");
            }
        }

        DiagnosticReport report = new DiagnosticReport();
        report.setPlatform(platform);
        report.setArch(arch);
        report.setJavaVersion(javaVersion);
        report.setHomeDir(homeDir);
        report.setTempDir(tempDir);
        report.setDataDir(dataDir);
        report.setFfmpeg(ffmpegPath);
        report.setSilkWasm(silkWasm);
        report.setWarnings(warnings);
        return report;
    }
}
