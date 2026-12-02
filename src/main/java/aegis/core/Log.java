package aegis.core;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

// ========================================
// 📝 Log — Aegis ファミリー標準のログ出力
// ========================================
// 📌 形式は Aegis ファミリー標準（COMMON-SPEC §6、2026-12-02 利用者判断。
// A.A.S ハブ src/util.ts / aegis-bot src/log.ts と同一）:
//   `2026-12-02 14:19:33 JST [WARN] [cwa] 本文`
// - 時刻は JST の壁時計表記（UTC の ISO は運用時に読みにくいため）
// - レベルタグ [INFO]/[WARN]/[ERROR] で grep と目視の両方をしやすくする
// - ソースタグ（コンポーネント名）で発生元を一目で分かるようにする
// ⚠️ トークン等の秘密情報はログに出さない（呼び出し側の責務でもある）
// 📌 ユーザー向けの CLI 出力（コマンドの実行結果・ブリーフィング本文・
// 通知本文）はログではないため本クラスを通さない。対象は診断ログのみ
public final class Log {
    private Log() {}

    // 📝 ログレベル。タグは enum 名そのもの（[INFO] / [WARN] / [ERROR]）
    public enum Level { INFO, WARN, ERROR }

    private static final ZoneId JST = ZoneId.of("Asia/Tokyo"); // 🕐 壁時計の基準
    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(JST);

    // 🕐 時刻を JST 壁時計表記にする（例: 2026-12-02 14:19:33 JST）
    public static String formatLogTime(Instant instant) {
        return TIME_FMT.format(instant) + " JST";
    }

    // 📝 1行分のログ文字列を組み立てる（テスト対象）
    public static String formatLogLine(Level level, String source, String message, Instant instant) {
        return formatLogTime(instant) + " [" + level + "] [" + source + "] " + message;
    }

    // 📝 1行分のログ文字列を組み立てる（現在時刻）
    public static String formatLogLine(Level level, String source, String message) {
        return formatLogLine(level, source, message, Instant.now());
    }

    // 🧯 エラーを原因チェーン (cause) まで 1 行に展開する（テスト対象）。
    // 取得失敗は本体の message だけでは DNS なのか接続タイムアウトなのか
    // 切り分けられないため、原因を最大4段まで連ねる（ファミリー標準の
    // describeError と同一規則）。2段目以降は例外クラス名を前置する。例:
    //   fetch failed ← ConnectTimeoutException: ...
    // 📌 HTTP ステータスは HttpStatusException の message に既に含まれる
    // （"HTTP 500 for ..."）ため、段への併記は message 経由で満たされる
    public static String describeError(Throwable err) {
        if (err == null) return "";
        List<String> parts = new ArrayList<>();
        Throwable cur = err;
        for (int depth = 0; depth < 4 && cur != null; depth++) {
            String name = cur.getClass().getSimpleName();
            if (name == null || name.isEmpty()) name = cur.getClass().getName();
            String msg = cur.getMessage();
            String s;
            if (msg == null || msg.isBlank()) {
                s = name;
            } else if (parts.isEmpty() || msg.startsWith(name)) {
                s = msg;
            } else {
                s = name + ": " + msg;
            }
            parts.add(s);
            cur = cur.getCause();
        }
        return String.join(" ← ", parts);
    }

    // 📝 INFO（標準出力）
    public static void info(String source, String message) {
        System.out.println(formatLogLine(Level.INFO, source, message));
    }

    // 📝 WARN（標準エラー出力）
    public static void warn(String source, String message) {
        System.err.println(formatLogLine(Level.WARN, source, message));
    }

    // 📝 WARN + 原因チェーン
    public static void warn(String source, String message, Throwable err) {
        warn(source, err == null ? message : message + " ← " + describeError(err));
    }

    // 📝 ERROR（標準エラー出力）
    public static void error(String source, String message) {
        System.err.println(formatLogLine(Level.ERROR, source, message));
    }

    // 📝 ERROR + 原因チェーン
    public static void error(String source, String message, Throwable err) {
        error(source, err == null ? message : message + " ← " + describeError(err));
    }
}
