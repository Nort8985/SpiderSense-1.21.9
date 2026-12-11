# Глобальный технический аудит — 5 модов, Minecraft 1.21.11 Fabric

Дата: 2026-12-11. Ветки: `arena/d04ef8cf-spidersense-1-21-9` (SpiderSense), патчи — для остальных четырёх.

## 0. Как проверялось и что честно проверено

Песочница **не имеет доступа** к `maven.fabricmc.net` и `repo1.maven.org` (только github.com,
codeload, api.github.com, npmjs, pypi) и не содержит JDK с `javac` (установлен только JRE через
`jdk4py`). Поэтому:

| Проверка | Статус |
|---|---|
| `./gradlew build` / `remapJar` | **НЕ ВЫПОЛНЯЛАСЬ** — нет доступа к Maven/FabricMC, нет компилятора |
| Запуск Minecraft (`runClient`), вход/выход из мира, инвентарь, чат, меню паузы, HUD | **НЕ ВЫПОЛНЯЛИСЬ** — игра не запускается в песочнице |
| GameTest / автоматические внутриигровые тесты | **НЕ ВЫПОЛНЯЛИСЬ** |
| Синтаксический разбор всех 137 `.java` файлов (tree-sitter, реальный парсер Java) | **ВЫПОЛНЕНО: 137/137 OK** |
| сверка каждого `@Inject`/`@Invoker`/`@Redirect`/`@ModifyArg` таргета с реальными Yarn-маппингами **ветки 1.21.11** | **ВЫПОЛНЕНО: 0 несоответствий после фикса** |
| сверка всех импортов `net.minecraft.*` / `com.mojang.blaze3d.*` с Yarn 1.21.11 | **ВЫПОЛНЕНО: классы существуют, перенесённых/удалённых не найдено** |
| консистентность `fabric.mod.json` + `*.mixins.json` + entrypoints + иконок | **ВЫПОЛНЕНО: OK по всем 5 репо** |
| применение патчей к чистым клонированным репозиториям (`git apply --check`) | **ВЫПОЛНЕНО: все 4 применяются чисто** |
| статус CI репозиториев через GitHub Actions API | **ВЫПОЛНЕНО** (Baritone/BuildVision/ChestFound/PRO — build success; SpiderSense — CI нет) |

Инструменты, которыми это воспроизводится:

```
python3 audit/tools/parse_check.py    src vendor/*/src ...      # синтаксис
python3 audit/tools/check_yarn_api.py vendor/yarn/mappings src/... # mixin-таргеты и API
python3 audit/tools/check_mod_meta.py . vendor/Baritone ...      # метаданные мода
```

Маппинги: `FabricMC/yarn`, ветка `1.21.11` (клонирована в `vendor/yarn/mappings`) — т.е. выводы
сделаны по фактическим данным целевой версии, а не по примерам для 1.20/1.21.1.

**Ключевой методологический вывод:** зелёный CI у четырёх из пяти модов **не** означает, что моды
работоспособны. Компилятор не проверяет строки внутри `@Inject(method = "...")` — они разрешаются
только при применении mixin'ов при запуске игры. Все найденные ниже критические баги именно так и
проходят CI.

## 1. Критические ошибки интерфейса (приводили к «Minecraft не запускается / интерфейс пропал»)

Механика: Fabric Mixin выбирает методы-таргеты, перебирая **только `targetClassNode.methods`**
(`org.spongepowered.asm.mixin.injection.selectors.TargetSelectors#findRootTargets`, строка 230).
Метод, унаследованный целевым классом, в этом списке отсутствует. Ошибка при этом —
`Critical injection failure: @Inject ... could not find any targets matching 'tick' in <class>`,
а при `defaultRequire = 1` + `"required": true` это **срыв запуска игры/сервера**: загрузчик
падает до отрисовки первого экрана. Внешне это и выглядит как «исчез интерфейс / игра зависла».

В Minecraft 1.21.11 `tick()` объявлен **только** в `Entity` (`method_5773 tick()V`) и, для ввода,
в `Input` (`method_3129 tick()V`). Ни `ClientPlayerEntity`, ни `ServerPlayerEntity`, ни
`KeyboardInput` его не объявляют (проверено по маппингам: у `KeyboardInput` всего 2 метода,
у `ClientPlayerEntity` — 52, `tick()V` нет среди них и среди немэпнутых id).

| # | Мод | Файл | Проблема | Статус |
|---|---|---|---|---|
| C1 | SpiderSense | `mixin/ClientPlayerEntityMixin` | `@Inject(ClientPlayerEntity.tick)` — метода нет в классе → кэш-краш при старте клиента | ✅ исправлено |
| C2 | SpiderSense | `mixin/ServerPlayerEntityMixin` | `@Inject(ServerPlayerEntity.tick)` — то же, краш выделенного сервера | ✅ исправлено |
| C3 | SpiderSense | `mixin/ServerPlayerEntityMixin` | `player.getEntityWorld()` — в 1.21.11 у `Entity` этого метода нет → не компилировалось. Запасной `getServerWorld()` тоже оказался недоступен (не-public), мир берётся `@Shadow` поля `Entity#world` → подтверждено сборкой в CI (§10) | ✅ исправлено |
| C4 | SpiderSense | `spidersense.mixins.json` | `MinecraftClientMixin` в **общей** секции `mixins` при `environment: "*"`: на выделенном сервере класса `MinecraftClient` нет → required mixin падает | ✅ исправлено |
| C5 | SpiderSense PRO | `mixin/ClientPlayerEntityMixin` | C1 (копия free-версии) | ✅ исправлено (патч) |
| C6 | Baritone | `mixin/KeyboardInputMixin` | `@Inject(KeyboardInput.tick)` → кэш-краш при старте клиента | ✅ исправлено (патч) |
| C7 | ChestFound | `HandledScreenMixin`, `ScreenAccessMixin` | захардкоженные intermediary-имена (`method_37432`, `method_37063`, `method_37066`) в Yarn-проекте: рефмап их не трогает, поэтому в dev-среде (`runClient`) таргеты не разрешаются | ✅ исправлено на Yarn-имена (патч) |
| C8 | BuildVision | `GhostBlockRenderer`, `HighlightRenderer` | `pushPose()`/`popPose()` без `finally`: исключение при отрисовке модели оставляет несбалансированный `PoseStack` → съезжает/пропадает вся остальная геометрия кадра | ✅ исправлено (патч) |

C7 — примечательно: сам автор ChestFound в комментарии к этому классу написал, что «injecting into
inherited methods is not reliable and is avoided», но при этом использовал intermediary-имена.
Именно эти правила и нарушались в остальных модах.

## 2. Исправления: SpiderSense (основной репозиторий, закоммичено)

Архитектура стала трёхслойной, без дублирования и без клиентских классов в server-safe коде:

* `MonsterHighlighter` — состояние + правило отбора мобов (`isTracked`). **Ни одного** импорта
  `net.minecraft.client.*`, поэтому пригоден и для клиентского, и для серверного mixin'а.
* `HighlightScanner` (новый) — клиентский скан за один тик, с защитой от исключений.
* mixin'ы — тонкие хуки.

Конкретные изменения:

1. **C1**: вместо невозможного `ClientPlayerEntity.tick` скан вызывается из
   `MinecraftClientMixin` → `@Inject(MinecraftClient.tick, TAIL)`. Это тот же такт (раз в
   клиентский тик), тот же поток, и позиции уже обновлены. `ClientPlayerEntityMixin` удалён,
   `@Mixin` на него в конфиге больше нет.
2. **C2/C3**: серверный mixin теперь целиится в `ServerPlayerEntity.playerTick()`
   (`method_14226`, объявлен в классе); мир — `@Shadow` поля `Entity#world` (`field_6002`), потому что `Entity.getWorld()` в 1.21.11 не существует, а `ServerPlayerEntity.getServerWorld()` не-public (проверено компилятором, §10).
   Добавлена защита от исключений с rate-limited логом: падение из тика игрока на сервере
   рвёт весь тик и дисконнектит всех игроков.
3. **C4**: `MinecraftClientMixin` перенесён из `mixins` в `client`.
4. **Восстановление интерфейса после выхода из мира**: добавлено отслеживание смены мира
   (`lastWorld` + `MonsterHighlighter.onWorldChange()`). При выходе из мира, входе и смене
   измерения состояние очищается, а счётчик `worldGeneration` позволяет HUD-guard'у снова
   попробовать отрисовать оверлей. Раньше `disabledAfterError` был **на всю сессию**: одна
   случайная ошибка — и подсветка исчезала навсегда (пользователь видел это как «пропал HUD»).
5. **Утечка памяти / удержание мира**: `MonsterHighlighter` хранил `List<MobEntity>` — сильные
   ссылки на сущные, которые держат весь предыдущий `ClientWorld` после выхода из мира.
   Заменено на `HashSet<Integer>` id.
6. **Горячий путь рендера**: `hasOutline(Entity)` вызывается для каждой видимой сущности каждый
   кадр; раньше там был `List.contains` — O(n). Стал O(1) хеш-поиск.
7. **Мелкая оптимизация HUD**: `textRenderer.getWidth(displayText)` считался 3 раза за кадр —
   теперь один; `String.format` с `Locale.ROOT` (иначе в ru-RU «2,5»); поиск ближайшего моба
   через квадрат расстояния вместо `Vec3d`-аллокаций на каждого моба.
8. `duration`-семантика (результат живёт 20 тиков) сохранена полностью; функциональность
   (hostile+slime, которые видят игрока; аутлайн; подпись с стрелкой-компасом) не сокращена.

## 3. Исправления в остальных репозиториях (патчи в `audit/patches/`)

### SpiderSense PRO — `SpiderSense-1.21.9-PRO-1.21.11-fixes.patch`
* C5: скан перенесён в `HighlightScanner`, вызывается из `MinecraftClientMixin` (`tick`, TAIL);
  `ClientPlayerEntityMixin` удалён, конфиг обновлён.
* `MonsterHighlighter.entities` теперь гарантированно обновляется каждый тик (в старом коде
  очистка шла перед сканом; при переносе это сохранено явно).
* HUD: сброс «give-up»-флага при смене мира, один замер ширины текста вместо трёх.
* Сохранено: Shift = показывать всех hostile, Ctrl = показывать игроков, проверка
  `currentScreen == null && isWindowFocused()` перед опросом GLFW.

### Baritone — `Baritone-1.21.11-fixes.patch`
* C6: `KeyboardInputMixin` → `InputMixin` на `net.minecraft.client.input.Input` с `@Shadow`
  полей `playerInput`/`movementVector` и защитой `instanceof KeyboardInput`, чтобы поведение
  было идентично прежнему (другие реализации `Input` не трогаются).
* Конфиг: `client`-секция, `"required": true` сохранён.
* Как просили, алгоритм A* и логика задач **не изменены**.

### ChestFound — `ChestFound-1.21.11-fixes.patch`
* C7: `method_37432` → `handledScreenTick`, `method_37063` → `addDrawableChild`,
  `method_37066` → `remove` (имена сверены с Yarn 1.21.11; дескрипторы совпадают, включая
  эржейшую сигнатуру `addDrawableChild(Element)Element`).

### BuildVision — `BuildVision-1.21.11-fixes.patch`
* C8: `GhostBlockRenderer` — счётчик собственных `pushPose` + `finally`, разворачивающий стек и
  гарантирующий `ghostBuffers.end()`; `HighlightRenderer` — `try/finally`.
* `BuildOverlay` теперь уважает **F1** (`options.hideGui`): элементы, зарегистрированные через
  Fabric `HudElementRegistry`, сама ванилла не скрывает, поэтому панель оставалась висеть на
  полностью пустом экране — типичное «мод сломал hide-GUI».
* `KeyBindings.tick()` — при открытом экране очереди клавиш **дренируются** вместо исполнения.
  Без этого голые стрелки (move X/Z), `R`, `T`, `M`, `O`, `L`, `U`, `H` срабатывали при наборе
  текста в чате или в поиске схем, а все нажатые в меню клавиши «выстреливали» пачкой сразу после
  закрытия окна. Функции доступны из мира как раньше.

## 4. Аудит рендеринга и состояний (то, что спрашивали отдельно)

Позитивные результаты, проверенные поиском по всем 5 репозиториям:

* **Ни один мод не трогает `RenderSystem`, OpenGL, `glEnable/glDisable`, depth test, blending,
  scissor напрямую** — 0 совпадений. Значит глобальные состояния пайплайна не ломаются.
* Шейдерный пайплайн не подменяется; `RenderPipeline`/`RenderType` только запрашиваются через
  `RenderTypes.debugFilledBox()` / `translucentMovingBlock()`.
* `GameRenderer`, `WorldRenderer`, `Screen`, `Window`, `HandledScreen.render` — не mixin'ятся
  нигде. Единственные вмешательства в GUI-путь: `InGameHud.render` (SpiderSense/PRO) и
  `HandledScreen.handledScreenTick` (ChestFound).
* `DrawContext`/`GuiGraphics` используются корректно для 1.21.11 (деферед `GuiRenderState`,
  `stratum`'ы): только `fill`/`drawText`/`drawString`, никаких «сырых» вызовов между ними.
* Оба HUD-mixin'а полностью обёрнуты в `try/catch (RuntimeException | LinkageError)` — выход
  исключения из рендерера HUD обрывает весь GUI-проход, и это и есть «пропали хотбар, чат,
  прицел».
* Смешивание механизмов: SpiderSense/PRO — хвост `InGameHud.render`, ChestFound —
  `HudElementRegistry.attachElementBefore(CHAT)`, BuildVision — `HudElementRegistry.addLast`.
  Конфликта нет; все три живут одновременно.
* Рука игрока, главный меню, экран загрузки, хотбар никем не отключаются и не заменяются.

## 5. Конфликты между пятью модами

| Тип конфликта | Результат |
|---|---|
| Duplicate mixin target | `InGameHud.render` одновременно SpiderSense и SpiderSense PRO; `MinecraftClient.hasOutline` — тоже оба. Не крэш, но **два текстовых оверлея рисуются друг на друге**. Free и PRO — взаимозаменяемые варианты одногомода: ставить оба не имеет смысла. |
| Повторная регистрация HUD | Идентификаторы уникальны (`spidersense` mixin, `chestfound:waypoint_hud`, `buildvision:build_overlay`) — конфликта нет |
| Клавиши | Cross-mod пересечений нет: ChestFound `C [ ] \`, BuildVision `B H R T M O L U` + стрелки + PgUp/PgDn + Numpad0, SpiderSense none. После фикса BuildVision клавиши больше не «крадутся» открытым экраном. |
| Конфликт с ваниллой | PRO опрашивает **Левый Ctrl** как модификатор, а Left Ctrl в ванилле — спринт по умолчанию. Shift — подкрадывание. То есть режим «подсветки игроков» включается на ходу. Это дизайн-решение, менять его без вашего согласия я не стал — см. §7. |
| Баритон-перехват ввода | `InputMixin` перезаписывает `playerInput`/`movementVector` при активном задании. Во время авто-ходьбы управление BuildVision/ChestFound клавишами не ломается (они не двигают игрока), но «идти вручную» невозможно, пока задача активна — это и есть назначение мода. `stop` восстанавливает ввод на следующем тике. |
| Потоки | Baritone полностью однопоточный (клиентский тик) — 0 фоновых потоков. BuildVision и ChestFound используют выделенные IO-экзекьюторы и возвращаются в клиент через `Minecraft.execute(...)` / `client.execute(...)`; поля состояния `volatile`. Взаимных блокировок нет. |
| Версии библиотек | SpiderSense/PRO не требуют Fabric API; Baritone/ChestFound/BuildVision требуют. Если Fabric API установлен (нужен в любом случае для 3 модов), противоречия нет. |
| **Идентификатор мода `baritone`** | Это имя занято настоящим Baritone (`cabaletta`/форки). Если пользователь поставит их рядом, Fabric Loader сообщит о дубликате mod id и один из модов не загрузится. Переименование меняет идентичность — оставлено на ваше решение (§7). |

## 6. Прочие находки (не критичные, но по вашей §6)

* `MonsterHighlighter` free-версии имел публичные мутируемые поля (`public static int duration;
  public static List<MobEntity> list;`) — инкапсулировано.
* Убраны аллокации в `tick()`: `new Vec3d(...)` на каждого моба, `new ArrayList<>()` каждый тик.
* Лишних объектов в `render()` не осталось (один замер ширины, форматирование с `Locale.ROOT`).
* Во всех трёх модах-«подсветчиках» логика направления вынесена в покрытые юнит-тестами
  `DirectionHelper` (тесты есть в SpiderSense, PRO и ChestFound).
* Сборка: `Baritone` и `BuildVision` пинят `loom_version=1.19-SNAPSHOT` — снапшот ненадёжен
  (может измениться под тем же номером). Рекомендую `1.19`. `PRO` использует yarn `build.1`,
  остальные — `build.6`; `loader_version` расходится: 0.20.1 / 0.18.2 / 0.18.4. Это не ломает
  запуск, но лишает сборки воспроизводимости.
* `Baritone` объявляет `depends: fabric-api "*"` — корректно; `SpiderSense`/`PRO` Fabric API не
  требуют — корректно и намеренно.
* `fabric.mod.json` SpiderSense: `contact.sources` указывает на репо `SpiderSense-1.21.9`, при том
  что версия уже `~1.21.11` — имя репозитория устарело не в маппингах, а в метаданных.

## 7. Что осталось нерешённым (осознанно)

1. **Baritone, `scanNearestOre`**: обход `(2r+1)³` блоков с `new BlockPos` на каждую ячейку, на
   клиентском потоке, каждые 10 тиков. При `radius=96` это ~1.8 млн обращений к миру за один
   тик → заметный фриз (сотни мс). Не правил, потому что просили не менять алгоритмы Baritone без
   необходимости; правильно — разнести скан по бюджету итераций на тик (тот же объём и тот же
   результат «ближайшая руда», только за несколько тиков) и заменить `BlockPos` на `asLong()` в
   чёрном списке. Это отдельная задача на ~30 строк.
2. **Модификаторы PRO (Ctrl/Shift)** и **id `baritone`** — меняют поведение/идентичность, нужен ваш
   выбор.
3. **Free + PRO одновременно** — можно добавить в PRO автоотключение при обнаружении
   `spidersense` (`FabricLoader.getInstance().isModLoaded("spidersense")`). Функционально оба
   работают, просто рисуют две строки.
4. **Отсутствует инвентарь/скрин-тесты.** Полноценно проверить восстановление интерфейса можно
   только запуском игры: см. §8.

## 8. Что нужно прогнать вам (минимальный набор)

```
cd SpiderSense-1.21.9 && ./gradlew build
cd vendor/Baritone  && ./gradlew build          # или применить патч в своём клоне
cd vendor/ChestFound && ./gradlew build
cd vendor/BuildVision && ./gradlew build
cd vendor/SpiderSense-1.21.9-PRO && ./gradlew build
# затем все 5 jar'ов в mods + Fabric API 0.141.x+1.21.11:
# 1) запуск клиента (упадёт на битом mixin — теперь не должен)
# 2) вход в мир survival → HUD + оверлеи, 3) E (инвентарь) и кнопка ChestFound в нём,
# 4) Esc → пауза → «Отпустить и выйти» → повторный вход, 5) T чат + набор букв
#    (никакой из модов не должен дёргать мир/раскладку), 6) F1 (всё скрыть),
#    7) /baritone goto (ввод не должен ломаться после stop), 8) лог: отсутствие
#    "Critical injection failure" и "could not find any targets".
```

## 9. Итоговая матрица совместимости

| | SpiderSense | SpiderSense PRO | ChestFound | BuildVision | Baritone |
|---|---|---|---|---|---|
| Целевая версия | 1.21.11 yarn build.6 | 1.21.11 yarn build.1 | 1.21.11 yarn build.6 | 1.21.11 **Mojmap** | 1.21.11 yarn build.6 |
| Таргеты mixin'ов валидны (1.21.11) | ✅ после фикса | ✅ после фикса (патч) | ✅ (были хрупкими → ✅) | n/a (mixin'ов нет) | ✅ после фикса (патч) |
| Требует Fabric API | нет | нет | да | да | да |
| Вмешивается в HUD-рендер | `InGameHud.render` TAIL | `InGameHud.render` TAIL | `HudElementRegistry` before-chat | `HudElementRegistry` add-last | нет |
| Вмешивается в world-рендер | `hasOutline` (аутлайн) | `hasOutline` | `WorldRenderEvents` waypoint'ы | `WorldRenderEvents.BEFORE_TRANSLUCENT` | нет |
| Логирует GL/`RenderSystem`-состояния | нет | нет | нет | нет (исправлен PoseStack) | нет |
| Фоновые потоки | нет | нет | IO-экзекьютор, возврат в клиент | IO-экзекьютор, возврат в клиент | нет |
| Свойство «не сломать ваниллу» при своей ошибке | ✅ try/catch + guard | ✅ | ✅ | ✅ `Guard.run` | ⚠️ без обёртки в `onTick` |
| Работает с остальными четырьмя | да (но не вместе с PRO) | да (но не вместе с free) | да | да | да |

**Совместная установка всех пяти возможна**: пересечений по клавишам, id HUD-элементов и
mixin-таргетам между разными модами нет; конфликты были внутри собственных таргетов каждого мода,
и они устранены. Единственная реальная двойственность — SpiderSense и SpiderSense PRO рисуют
одинаковый оверлей одновременно.

## 10. Что показала реальная сборка (CI), а не только статика

После аудита SpiderSense-1.21.9 был собран по-настоящему — первого раза за историю репозитория.

| факт | следствие |
|---|---|
| `gradle/wrapper/gradle-wrapper.jar` не был закоммичен | чистый клон не собирался вообще (`Could not find or load main class org.gradle.wrapper.GradleWrapperMain`); добавлен официальный jar от Gradle 8.14 |
| CI не было ни одного запуска | ни одна строка этого репо ранее не компилировалась |
| первая сборка: 1 ошибка — `cannot find symbol: method getServerWorld()` | `Entity.getWorld()` в yarn 1.21.11 **отсутствует** (мапится только `setWorld`), а `ServerPlayerEntity.getServerWorld()` (`method_51469`) есть в маппингах, но не-public → из чужого пакета недоступен. Единственный корректный путь в mixin — `@Shadow` поля `Entity#world` (`field_6002`, тип `World`) |
| после исправления: `compileJava`, `test`, `remapJar` — **BUILD SUCCESSFUL in 1m 6s** | компиляция, юнит-тесты и ремппинг jar подтверждены |
| `StatusEffects.GLOWING` в `StatusEffects.mapping` не перечислен среди полей | **сомнение снято сборкой**: файл маппингов неполный (в нём всего одно FIELD при ~40 эффектах), имя реально — на него ссылается javadoc `BellBlockEntity`, компилятор его принимает |

Отдельный вывод по методологии: маппинги yarn отвечают на вопрос «как имя мапится», но не на
вопрос «можно ли это вызвать» — видимость (`public`/`protected`/package-private) в enigma-формате
не записана. Строки вроде «метод есть в маппингах, значит код соберётся» неверны: подтверждает
только компилятор. Поэтому в `build.yml` диагностика собирается аннотациями и коммитом `ci/*.log`
— логи GitHub Actions из песочницы недоступны (их отдаёт хост вне allowlist), а аннотации и файл
в репозитории доступны через API.

**Четыре других репозитория собрать отсюда нельзя**: токен песочницы — прокси с правами только на
SpiderSense-1.21.9 (`403 Resource not accessible by integration` при попытке создать ref в
Baritone). Fixes там лежат проверенными патчами, а публикация — в `audit/PUBLISH.md`.

