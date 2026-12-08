# DESIGN — AEGIS (Java) 作り直し設計

この文書は、旧実装（単一パッケージ `aegis`、v1.12.1）を責務別パッケージ
構成で書き直した際の対応表と判断記録を残すものです。**機能パリティが
絶対条件**であり、出力文面・イベント ID 規則・保存形式・設定形式は旧と
同一に保っています（旧 `data/` と `config.json` をそのまま引き継げます）。

## 構成対応表（旧 → 新）

| 旧（`aegis` パッケージ） | 新 | 備考 |
| --- | --- | --- |
| Json.java | aegis.core.Json | JSON パーサ/ライタ |
| Models.java | aegis.core.Event / Severity / Location / Scale | モデルを1クラス1ファイルに分割。Version は新規に分離 |
| Config.java | aegis.config.AppConfig | 設定形式は完全互換 |
| HttpFetch.java | aegis.net.Http | リトライ（ネットワーク/5xx、最大3回、1秒→3秒）・gzip 手動展開 |
| ProxySupport.java | aegis.net.ProxyEnv | 環境変数プロキシ（ローカルバイパス・Basic 認証） |
| A2s.java | aegis.a2s.A2sClient / A2sConvert / WarningTracker | REST クライアント、イベント変換、警報の世代管理を分離 |
| A2sStream.java | aegis.a2s.A2sStream | SSE 解析・再生ガード・重複排除・再接続バックオフ |
| Quakes.java | aegis.parse.QuakeParser | 複数電文マージ（種別ランク・40km 近接・深さセンチネル） |
| Eew.java | aegis.parse.EewParser | 予報/警報・scaleTo 99・到達予測（S波 3.5km/s フォールバック） |
| Tsunami.java | aegis.parse.TsunamiParser | グレード別区域テキスト（各4件＋ほかN区域） |
| （段階4で新規） | aegis.parse.AdvisoryParser / AdvisoryLabels | 警報系10種別の汎用変換（薄い種別別変換＋共通レンダラ）とラベル・色の正典表（判断記録10） |
| JmaWeather.java | aegis.weather.JmaForecast / WeatherTables | 気象庁予報・週間/時刻テーブルの整形 |
| Sources.java | aegis.weather.OpenMeteo / aegis.radar.Radar | Open-Meteo（モデル明示・サフィックスキー）とレーダー |
| TyphoonRadar.java | aegis.radar.Radar | JMA ナウキャスト レーダー HTML・タイル計算 |
| NewsSource.java | aegis.news.NewsFeed | NHK RSS（cat0+cat1 統合・災害キーワード優先・最大8件） |
| Notify.java | aegis.notify.Notifiers | Discord/汎用 Webhook・デスクトップ通知 |
| Store.java | aegis.store.SeenStore | seen.tsv（30日剪定）/ history.tsv（10,000行→5,000行ローテーション） |
| Engine.java | aegis.app.Engine | ポーリング・通知判定・定時ブリーフィング |
| Assistant.java | aegis.app.Assistant | 自然文 Q&A |
| Main.java | aegis.app.Main / aegis.app.Dashboard | CLI と Web ダッシュボードを分離 |
| AegisTest.java | aegis.test.AegisTest / A2sTest / TestKit | 検証範囲は同等（判断記録4） |
| FixtureCheck.java | aegis.test.FixtureCheck | 実キャプチャ検証の手動ツール（判断記録6） |

## A2S 公開契約への従い方

- REST `GET /v1/events`（kind/since/limit）と `GET /v1/status`、SSE
  `GET /v1/stream`（Bearer トークン）を使用。
- SSE の `ready` フレーム前に届いたイベントは再生として状態同期のみに
  使い、通知しない。到着済み判定はキー + `updatedAt`。
  再接続バックオフは 5秒→10秒→30秒→60秒。
- トークンは `config.json`（`a2s_url`/`a2s_token`）または環境変数
  `A2S_URL`/`A2S_TOKEN`（優先）からのみ読む。コード内蔵はしない。

## 判断記録

1. **パッケージ分割**: 旧の単一パッケージ（19ファイル）を責務別11
   パッケージ（27ファイル）に再編した。見通しとテスト容易性のためで、
   機能・出力・保存形式は変更していない。テスト対象メソッドはテストが
   別パッケージになったため public にしている（各クラスに明記）。
2. **バージョン振り直し**: 作り直しに伴い 1.0.0 とした（旧は v1.12.1）。
   `aegis.core.Version` が単一の定義箇所。
3. **依存ゼロ・素の javac を維持**: Gradle/Maven は導入しない。旧運用
   （build.sh/build.bat の一括ビルド、オフライン再現、CI の軽さ）を
   そのまま継続できるため。CI は依存解決なしで完結する。
4. **テスト方式と件数**: JUnit は導入せず main 方式を維持（判断3と整合）。
   新テストは 352 件（AegisTest 142 + A2sTest 210）で、旧の 456 件より
   少ない。旧テストにあった重複した文字列検証を代表ケースへ集約した
   ためで、検証範囲（A2S 変換・SSE・地震マージ・警報世代・天気・
   ニュース・レーダー・エンジン・通知・ダッシュボード）は旧と同等に
   保っている。
5. **stations.tsv の保持**: `data/stations.tsv`（4,361地点）と
   `tools/generate_stations.py` は現行コード未使用だが、旧リポジトリと
   同じくデータ資産として保持する。
6. **FixtureCheck の改善**: フィクスチャ不在時に例外で落ちず、スキップ
   を表示して正常終了するようにした。手動ツール・CI 対象外という
   位置づけは旧と同じ。
7. **警報の世代管理**: A2S の警報イベントはコード単位で届くため、
   `WarningTracker` が officeCode + コードの出現/消滅から世代
   （generation）を進め、旧実装の eventId 規則
   `warn-<officeCode>-<code>-g<generation>` を再現する。
8. **時刻依存テストの固定時刻化**: A2sTest の Open-Meteo 時間別テーブル
   検証は、当初フィクスチャ時刻を `LocalDateTime.now()`（次の正時）から
   組み立てていたため、3時間ブロックの割り当てが開始時刻の3での剰余に
   依存し、実行時刻の1/3でのみ合格する時刻爆弾になっていた（14時台は
   合格・15時台は失敗で発覚）。基準時刻を3時間区間の境界である
   2026-11-28 15:00 に固定し、期待値もそこから導く形に直した。実装側の
   `OpenMeteo.hourlyRows(hourly, now)` はもともと時刻を引数で受ける
   設計のため変更なし。A.A.S 再構築でも旧テストに実電文フィクスチャが
   EventStore の72時間保持ガードを越える同種の時刻爆弾があった経緯が
   あり、時刻が絡むテストは「相対フィクスチャ（now−Δで自己整合）」か
   「固定時刻」のどちらかに統一する。
9. **JmaForecast の基準時刻の差し替え可能化（判断8の続き）**: A2sTest の
   気象庁予報検証は、固定日時フィクスチャ（2026-11-28）に対して
   `JmaForecast.parseForecast` 内部の現在時刻依存（降水確率の経過枠
   フィルタと、気温の今日/明日振り分け）に晒されており、最後の
   降水確率枠が終わる 2026-11-29 06:00 を過ぎると「降水確率:」が
   本文から消えて恒常的に失敗する時刻爆弾になっていた（2026-11-28 の
   CI は枠が生きていたため合格、2026-11-30 の CI で発覚）。同クラスの
   `popsText` / `popsRows` が既に持つ「後方互換の短い形＋時刻引数の形」
   の対に倣い、`parseForecast(data, loc, now)` と
   `tempsText(data, areaCode, today)` を追加し、従来の形は実行時刻で
   委譲する（本番の取得経路 `fetchForecast` の挙動は不変）。テストは
   基準時刻をフィクスチャ当日の 2026-11-28 13:00 に固定し、経過した
   6〜12時枠が落ちて 12〜18時枠が本文に残ることまで検証する
   （A2sTest は 212 件に増加）。

10. **警報系10種別の追加と汎用モデル（2026-12-01、Aegis 系全体統一・
    段階 4）**: 従来は地震・EEW・津波・警報・台風の5種別だけを扱い、
    ハブが配信する残り10種別（洪水予報・土砂災害警戒情報・竜巻注意
    情報・記録的短時間大雨情報・線状降水帯・火山情報・河川・ダム・
    熱中症警戒アラート・避難情報）を検証・SSE フィルタで無言で落として
    いた。段階 4 で全15種別へ拡張した。実装は種別ごとの専用パーサを
    10個増やすのではなく、bosai の AdvisoryItem モデル（タイトル＋
    メタ行＋本文行）と Android の汎用表示に倣い、`AdvisoryParser` の
    薄い種別別変換＋共通レンダラで Event 化する汎用モデルとした。
    ラベルと色は `AdvisoryLabels` の表に集約し、文言・色は Aegis Bot
    の embed 正典（避難情報の警戒レベル色 L3 #d32f2f / L4 #8e24aa /
    L5 #212121、レベル不明 #ef6c00、解除 #78909c、地区表示は先頭
    10件＋ほかN地区を含む）へ揃えた。色はこのクライアントの通知が
    テキスト形式のため `Event.colorHex` に保持するに留める。
    時刻は発表のみの種別を「発表時刻」、河川・ダムを「観測時刻」と
    明示し、発生時刻とは書かない（共通仕様 §2）。出典は既存形式
    （出典: {source} / {occurredAt}）を保ち、避難情報だけは公式
    ポータル由来なら都道府県ポータル名、非公式フォールバック
    （Yahoo!天気・災害）なら媒体名を出典にし、本文にも非公式である
    旨を明示する（Bot の規則）。通知は既存種別と同じ経路
    （Engine の重複排除・重要度フィルタ）にそのまま流し、種別ごとの
    通知可否の線引きは設けない。河川・ダムだけは例外で、ハブが
    状態遷移のときだけ SSE 配信する種別であり、REST の現在値一覧を
    通知へ流すと観測所の数だけ初回通知が飛ぶため、REST ポーリング
    の対象外として SSE でのみ受ける（川の防災情報の取り込みは本番
    で無効化されており実イベントは無い。空・欠測のフィクスチャで
    エラーにならないことをテストで固定した）。検証は種別別の変換
    テストに加え、全15種別を1件ずつ検証→変換へ流してどれも落ちない
    「無言破棄なし」テストを追加した（A2sTest 229 → 333 件）。

11. **EEW 本文にも発生時刻を表示する（2026-12-01、Aegis 系全体統一・
    段階 5）**: EEW の本文は発表時刻のみを表示し、発生時刻
    （originTime）は同一視と到達予想にだけ使っていた。共通仕様
    （地震・EEW は発生・発表の両方を表示する）への準拠として、
    原表記がある場合は「発生: …」を発表の前に併記し、無い電文では
    節ごと落とす。Python 版（aegis）も同じ修正を行った（両者は
    基準クライアント）。

### 津波ラベルを Aegis Bot の正典へ統一（2026-11-30、Aegis 系全体統一・段階 1）

- 系全体の監査で、(1) 津波の区域 grade の `Unknown` を「津波予報」
  と訳していた誤り、(2) 地震の津波の見通し（tsunamiKind）の文言が
  Bot と別系統（「津波注意報レベル」「津波の有無は確認中」等で、
  NonEffective が確認中に落ちていた）、が判明した。
- ラベル表を `aegis.parse.TsunamiLabels` に一本化し、文言を Bot の
  正典へ統一した。grade の Unknown・表に無い値は中立な「津波情報」
  （津波予報は確定した区分なので未知へ被せない）、tsunamiKind の
  表に無い値は「調査中」、国外の Unknown は「情報なし」。
- 津波イベントの見出しで、警報級の区域が無い場合のラベル
  「津波予報/情報」は「津波情報」に改めた（Bot の見出し規則と同一）。

## 未再現・未検証

- **未再現の機能はない。** 旧実装の全機能（CLI 7コマンド、ブリーフィング、
  常駐監視、SSE、ダッシュボード、Q&A、全通知経路、履歴、自己診断）を
  再実装した。
- **実ネットワーク検証は未実施**: この VM から実 A2S・気象庁等への直接
  接続は制約があり、ライブ取得の確認はできていない（旧実装もこの VM
  では未検証だった）。単体テスト 589 件（AegisTest 151 +
  A2sTest 438、2026-12-04 に `./build.sh` で実測し全件
  合格。判断記録 15・16 参照）と jar のスモーク確認
  （`version` / `history`）で代替した。実環境での確認は利用者側の
  ビルド・実行時に行う。

## Aegis 系共通仕様

本コンポーネントは「Aegis 系共通仕様」（正本: aegis-bot リポジトリ
`docs/COMMON-SPEC.md`、2026-12-01 正式化）に従う。仕様本文は正本を
参照すること（写しは置かない）。本コンポーネント固有の例外は次の
とおり:

- **河川・ダムは REST ポーリング対象外（SSE のみ）**（判断記録 10）:
  ハブの REST 現在値一覧は全観測所分あり、ポーリングへ含めると
  初回に観測所の数だけ通知が飛ぶため。状態遷移は SSE で届く。

### ログ標準への適合（2026-12-02、COMMON-SPEC §6）

- 診断ログをファミリー標準形式
  `YYYY-MM-DD HH:mm:ss JST [LEVEL] [source] 本文`（COMMON-SPEC §6、
  2026-12-02 利用者判断）へ移行し、適合済みとした。移行前の形式は
  `[source] 本文 + e.getMessage()` で、時刻もレベルも無かった。
- 実装は `aegis.core.Log` に一本化した（JST 壁時計、レベルは
  INFO / WARN / ERROR、ソースタグはコンポーネント名）。エラーは
  原因チェーンを最大4段まで ` ← ` で連ね、各段に例外クラス名を
  併記する describeError 形式で1行に記録する。秘密情報はログに
  出さない（従来どおり A2S トークン・Webhook URL は記録しない）。
- ユーザー向けの CLI 出力（コマンドの実行結果・ブリーフィング本文・
  通知本文）はログではないため移行対象外とした。

12. **Coverage expansion to 18 kinds + LPGM/tsunami-observation extensions (2026-12-02)**: Added `quake-advisory` (category label + keyword, 警戒=CRITICAL/red, 注意・北海道・三陸=HIGH/orange), `weather-info` (category/areas/office/headline/text), and `power-outage` (utility/pref/status, municipality + district householdsLabels, total label, reportedAt labelled 発表時刻, transition, sourceUrl) via the existing AdvisoryParser generic model and AdvisoryLabels canon. REST polling includes the three new kinds (limits 20/20/100); the recorded river/dam SSE-only exception is unchanged. Extensions pass through A2sConvert into the dedicated parsers: EEW `lgForecast` + per-area `lgFrom/lgTo` are displayed as plain LPGM classes 1–4 (explicitly not the shindo scale), quake `lg` is displayed as observed LPGM (max/areas/stations), and tsunami `observations` are displayed (station, offshore marker, height label, observed time; cap 6 + ほかN地点). No hub field in this expansion is silently dropped: every field above is rendered, with two explicit representation choices — for `power-outage`, the identifier fields `utilityId`/`prefCode` are represented by their hub-provided display counterparts `utilityName`/`prefName`, and the numeric `households`/`lessThan` values are represented by the hub-provided `householdsLabel` display strings (the labels are the hub's canonical rendering of exactly those numbers, including the 「未満」 case); `transition` values are mapped to Japanese labels (unknown values pass through raw). For quake `lg`, `category` is rendered as 「カテゴリN」 alongside max/areas/stations. Product differences: none newly introduced by this expansion — there is nothing in the three new kinds or the three extension fields that this text-notification client cannot display, so no display exception is recorded. Family log standard: this branch was cut before the log standard landed in main (PR #9) and was rebased onto it; this change adds no new logging of its own, and the diagnostics it touches in A2sStream/Engine go through the family-standard `aegis.core.Log` like the rest of the client.
13. **Telecom-outage expansion to 19 kinds (2026-12-02)**: Added `telecom-outage` （通信障害情報， hub DESIGN record 28) via the existing AdvisoryParser generic model and AdvisoryLabels canon, following the same pattern as the coverage expansion (record 12). The hub event is active-set like `power-outage` with the carrier as scope: `carrier`/`carrierName`, `status` (`degraded` / `down` / `recovered`, where `recovered` is delivery-only), `areas` (docomo rows carry a per-prefecture `status`; rakuten/softbank rows carry none), `startedAt`, `endedAt`, `detail` (≤300 chars), `reportedAt`, `time`, and `sourceUrl` are all rendered — carrier name in the title and a 事業者 meta item, status always as a Japanese label （利用しづらい / 利用不可 / 復旧； unknown values pass through raw, never silently mapped), docomo per-area status alongside each area name (cap 10 + ほかN件， the same remainder convention as evacuation districts), detail as 概要， and the three times under meaning-exact labels （発生時刻 = startedAt, 復旧時刻 = endedAt, 掲載時刻 = reportedAt, the hub's representative `time` as occurredAt). Severity/colour: down = HIGH/#d32f2f, degraded = MEDIUM/#ef6c00, recovered = MEDIUM/#43a047 (the power-outage recovered colour). REST polling includes the new kind (limit 100, like power-outage); the recorded river/dam SSE-only exception is unchanged. No hub field is silently dropped, with one explicit representation choice — the identifier field `carrier` is represented by its hub-provided display counterpart `carrierName` (the same choice record 12 made for power-outage's `utilityId`/`prefCode`). Product differences: none newly introduced by this expansion — there is nothing in this kind that this text-notification client cannot display, so **no display exception is recorded** (the no-exception statement of record 12 remains true). Family log standard: this change adds no new logging of its own; the count strings it touches in A2sStream/Engine already go through the family-standard `aegis.core.Log`.
14. **Review-findings fixes: validated JMA nowcast frame selection, JMA-primary radar, strict Open-Meteo model keys (2026-12-02)**: From the family-wide map-migration/review report (§2.6). (a) `Radar.parseJmaFrame` no longer adopts the first `targetTimes_N1.json` element unvalidated: it selects, among elements with `basetime == validtime`, the maximum 14-digit `validtime`, strictly parsed as a real UTC datetime (the Python client's `parse_jma_nowcast_latest` semantics). When no valid frame exists it returns null and logs the failure via the family logger (`[radar]`); `Radar.ageText` with an invalid epoch now returns 「観測時刻を取得できませんでした」 instead of fabricating 「約0分前の観測」. (b) Radar primary/secondary is unified to the family order — JMA nowcast PRIMARY, RainViewer SECONDARY: the dashboard attempts and shows the JMA section first and falls back to RainViewer only when JMA is unavailable (previously RainViewer was primary and JMA showed only on its failure). The JMA section zoom is aligned from z8 to z10, matching the dashboard guidance text (「ズーム10まで原生解像度」) and the Python client's JMA section (z10; its RainViewer section remains z8 here as the base grid with z7 rain tiles). (c) `OpenMeteo.arrJma`/`arrEcmwf` no longer fall back to unmarked (model-less) response keys — a substitution the Python implementation explicitly forbids, since unmarked values may come from another model. A missing suffixed key is now an explicit failure: logged via the family logger (`[open-meteo]`) and surfaced to the caller as `OpenMeteo.ModelDataException`; the dashboard's weather-table path also logs the failure (`[dashboard]`) instead of silently dropping the section. Verified non-issues in the same review pass: the NHK RSS host is already the family standard `www3.nhk.or.jp`, and this repo has no prefecture forecast-office fetch table to align (locations carry user-configured JMA codes; `EewParser`'s table is a code→name table, not a fetch table, and was left unchanged).
15. **総仕上げ監査: 未表示種別・前提・テスト件数の是正（2026-12-03）**:
    (a) ハブ（A.A.S）の種別は 26 種別に増えているが、本クライアントが
    扱うのは従来の 19 種別のままである（`A2sConvert.EVENT_KINDS`）。
    未対応の 7 種別（tide / lightning / marine-warning /
    marine-forecast / forecast / outlook / fdma-report）は検証と
    SSE フィルタの対象に含まれないため、ハブから配信されても記録も
    件数も残さずに落ち、表示されない。判断記録 12・13 の「無言破棄
    なし」は、対象とした種別とフィールドの範囲での記述であり、
    ハブの全種別を指すものではない。7 種別の表示可否は未決定
    （表示するかどうかは別途判断する）。
    (b) 前提の訂正: 判断記録 10 にある「川の防災情報の取り込みは
    本番で無効化されており実イベントは無い」は失効した。ハブは
    2026-12-03 に河川取り込みを再開し（ハブ v0.13.0）、ダムも
    含めて実イベントが流れる状態にある。残る確認事項は、本
    クライアントで実イベントの表示を確認することである。
    (c) テスト件数の是正: 判断記録 4 の 352 件（AegisTest 142 +
    A2sTest 210）と README の 547 件が食い違っていた。
    2026-12-03 に `./run.sh unittest` を実際に実行し、AegisTest
    151 件 + A2sTest 396 件 = 547 件・全件合格を確認した。
    README の 547 件が現在の正であり、352 件は判断記録 4 の
    時点の旧数である（その後の種別拡張で A2sTest が増えた）。
    「未再現・未検証」の節の現行値としての記述は 547 件へ是正した。

16. **道路規制情報（road-closure）の表示追加（2026-12-04）**:
    利用者の判断（2026-12-04「クライアントも含めて全部」）により、
    ハブ種別 27 `road-closure`（国土交通省「道路情報提供システム」
    地域別一覧 + NEXCO東日本発表 RSS。ハブ判断記録 47）を本
    クライアントでも表示する。判断記録 15 (a) の未表示種別の
    会計は次のとおり変わる: ハブは 27 種別、本クライアントが
    扱うのは 20 種別となり、未表示のまま残るのは従来の 7 種別
    （tide / lightning / marine-warning / marine-forecast /
    forecast / outlook / fdma-report）で増減はない（road-closure
    は判断記録 15 の時点ではハブにも無かった新種別）。
    - 実装は既存の汎用モデル（`AdvisoryParser` の薄い種別別変換＋
      共通レンダラ）へ `roadClosure` を追加し、ラベル・色は
      `AdvisoryLabels` へ集約した。種別名は公式サイトと同じ
      「道路規制情報」。色は Bot の embed 正典にこの種別がまだ
      無いため、本クライアント内の有効集合型の先例（停電情報）に
      倣い、通行止め中 #e64a19・解除 #43a047（停電・通信障害の
      復旧色）とした。Bot 側に正典ができたら揃え直す。
    - 表示項目: ハブの全フィールドを落とさない。タイトルはハブの
      見出し（MLIT は組み立て済み、RSS は発表タイトル）をそのまま
      使い、解除（status="lifted"、最後に有効だった内容のまま
      届く）はタイトル末尾へ「（解除）」を付けて明示する（洪水・
      土砂の解除表記と同じ流儀）。メタ行に都道府県・路線
      （路線番号がある場合のみ併記）・方向・区間・原因・状態・
      道路種別・管理者と、意味を取り違えないラベル付きの時刻
      （規制開始時刻 = startedAt / 解除予定時刻 = liftPlannedAt /
      発表時刻 = announcedAt）と規制延長を出す。本文行に冬期
      通行止めの旨・備考・出典 URL を出す。代表としての扱い
      （無言破棄ではない明示的な代表選択）: `sectionStart` /
      `sectionEnd` は区間表記 `section` に内包されるため個別には
      出さない。`provider` は管理者表記と出典（MLIT 一覧 /
      NEXCO東日本）で判別できるため個別には出さない。原因は
      分類ラベルと出典原文（causeText）を併記する（分類は原文
      からの導出のため、どちらか一方にしない）。未知の分類・
      道路種別の値は他の語彙と同じく素通しする。
    - 受信経路は SSE のみとし、REST ポーリング対象外とする
      （判断記録 10 の河川・ダムと同じ理由）: 有効集合が平常時
      約1,300件あり、ハブは接続時のスナップショット再生から
      この種別を除外して遷移（新規・更新・解除）のみを SSE
      配信する（ハブ判断記録 47）。REST で現在値一覧を取ると
      初回に大量の通知が飛ぶため、`ADVISORY_FETCH_LIMITS` へは
      載せない。このため切断中に起きた遷移は再接続後も届かない
      （河川・ダムと同じ既存の割り切り）。
    - 検証: MLIT 由来・NEXCO RSS 由来の実キャプチャ形状
      （aegis-lib-road-closure の 2026-12-03 実取得フィクスチャ
      由来）にハブの封筒を付けたフィクスチャで変換を検証し、
      解除・冬期・未知分類の分岐と、全20種別の「無言破棄なし」
      テストへ組み込んだ。テストは 589 件（AegisTest 151 +
      A2sTest 438、2026-12-04 に `./build.sh` で全件合格）。
      実ネットワークでの表示確認は未実施（「未再現・未検証」の
      節のとおり利用者側の実行時に行う）。

17. **ハブの新規 2 種別は未表示であり、表示可否は未決定（2026-12-08、Aegis 系監査の是正）**:
    ハブ（A.A.S）の種別は 29 種別に増えている（種別ライブラリ基盤
    aegis-lib-core v0.5.0 の語彙）。新規 2 種別は userquake（揺れ情報、P2P地震情報のユーザー揺れ検知）と hazard-risk（危険度分布、気象庁キキクル）
    で、いずれもハブ側のみで、本クライアントは未対応である。
    本クライアントが扱うのは従来の 20 種別のままである
    （`A2sConvert.EVENT_KINDS`）。未表示のまま残るのは 9 種別
    （tide / lightning / marine-warning / marine-forecast /
    forecast / outlook / fdma-report / userquake / hazard-risk）
    となる。判断記録 16 の「ハブは 27 種別、未表示は 7 種別」という
    会計は本記録で是正する（当該記録自体は書き換えない）。
    9 種別の表示可否は未決定（表示するかどうかは別途判断する）。
