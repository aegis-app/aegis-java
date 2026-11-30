# CHANGELOG

## Unreleased

### 修正
- EEW の本文に発生時刻（originTime）を併記するようにした（従来は発表時刻のみ。地震と同じく発生・発表の両方を表示する形へ。Aegis 系全体統一・段階 5）

### 追加
- 対応種別を全15種別へ拡張した（Aegis 系全体統一・段階 4）。新たに指定河川洪水予報・土砂災害警戒情報・竜巻注意情報・記録的短時間大雨情報・線状降水帯・火山情報・河川・ダム・熱中症警戒アラート・避難情報を、検証・SSE 受信・REST 取得・通知の全経路で扱う。変換は種別ごとの薄い変換＋共通レンダラの汎用モデル（`AdvisoryParser`）とし、ラベル・色は Aegis Bot の正典に沿った表（`AdvisoryLabels`）へ集約した。発表のみの種別は「発表時刻」、河川・ダムは「観測時刻」と明示し、避難情報は公式ポータルと非公式フォールバック（Yahoo!天気・災害）で出典表記を区別する。河川・ダムは状態遷移が SSE でのみ配信される種別のため REST ポーリング対象外とした

### 修正
- 津波の区域 grade で Unknown を「津波予報」と表示していた誤りを修正し、津波ラベル（grade / tsunamiKind）の文言を Aegis Bot の正典へ統一した（ラベル表を TsunamiLabels に一本化。Aegis 系全体統一・段階 1）

## v1.0.0（2026-11-28）

### 追加
- 旧実装（v1.12.1、単一パッケージ構成）を責務別パッケージ構成
  （aegis.core / config / net / a2s / parse / weather / news / radar /
  notify / store / app）で全面再実装し、バージョンを 1.0.0 に振り直した
  初版。機能・出力文面・保存形式・設定形式は旧実装と同等（詳細は
  DESIGN.md の対応表と判断記録）。
- 単体テスト 352 件（AegisTest 142 件 + A2sTest 210 件、ネットワーク不要）。
- 統一開発手順（Issue → ブランチ → PR → Rebase and merge）の土台として
  .github テンプレート・CONTRIBUTING.md・LICENSE・CODE_OF_CONDUCT.md・
  SECURITY.md・CI（JDK 21 + ./build.sh）を整備。
