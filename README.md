# SpiderSense

A Minecraft Fabric mod that enhances your awareness by highlighting hostile mobs and slimes that are looking at you.

## English

### Features

- **Continuous Surveillance**: Highlighting works constantly while you're in survival mode
- **Intuitive Outlines**: Hostile mobs and slimes that can see you are outlined on the client side for easy identification
- **Visual Glow**: Mobs receive a glowing effect on the server side, making them stand out even in darkness
- **HUD Threat Readout**: The name and distance of the closest watcher are shown above the hotbar
- **Direction Arrow**: A 2D compass arrow (↑ ↗ → ↘ ↓ ↙ ← ↖) is drawn next to the mob name, pointing towards the closest threat
- **Survival Mode Only**: Mod only activates in survival mode, so creative/building won't be disturbed
- **Range Adaptive**: Detects mobs within a 32×16×32 block box around you (16 blocks horizontally, 8 blocks vertically)

### How It Works

The mod continuously scans for MobEntities (hostile mobs and slimes) in a box of ±16 blocks horizontally and ±8 blocks vertically around the player. When a mob has line of sight to the player (`canSee(player)` returns true), it gets highlighted:

- **Client Side**: White outline appears around the mob
- **Server Side**: Mob glows with the glowing effect, refreshed while it can see you and fading about 2 seconds after it loses sight
- **HUD**: The closest watcher is named on screen together with its distance in blocks and a direction arrow pointing at it

This creates a "Spider-Sense" like ability, alerting you to nearby threats that are aware of your presence.

### Installation

#### Player Installation

1. Download the latest release from [GitHub Releases](https://github.com/Nort8985/SpiderSense-1.21.9/releases)
2. Place the .jar file in your Minecraft `mods` folder
3. Make sure you have Fabric Loader installed
4. Launch Minecraft with Fabric

#### Dependencies

- Minecraft 1.21.11
- [Fabric Loader](https://fabricmc.net/use/) >= 0.17.3 (built and tested with 0.20.1)
- Fabric API is **not** required

### Building from Source

If you want to build the mod yourself:

```bash
git clone https://github.com/Nort8985/SpiderSense-1.21.9.git
cd SpiderSense-1.21.9
./gradlew build
```

The built .jar will be in `build/libs/`.

Built with [Fabric Loom](https://fabricmc.net/develop/) 1.13.3, Yarn mappings `1.21.11+build.6`, Java 21.

## Русский

### Функции

- **Постоянное наблюдение**: Выделение работает постоянно в режиме выживания
- **Интуитивные контуры**: Враждебные мобы и слизи, которые вас видят, обведены контуром на стороне клиента для лёгкого распознавания
- **Визуальное свечение**: Мобы получают эффект свечения на стороне сервера, что делает их заметными даже в темноте
- **Индикатор угрозы на HUD**: Имя и дистанция до ближайшего наблюдающего моба отображаются над горячей панелью
- **Только режим выживания**: Мод активируется только в режиме выживания, так что творчество/строительство не будет потревожено
- **Адаптивный диапазон**: Обнаруживает мобов в области 32×16×32 блока вокруг вас (16 блоков по горизонтали, 8 по вертикали)

### Как это работает

Мод постоянно сканирует MobEntities (враждебные мобы и слизи) в области ±16 блоков по горизонтали и ±8 блоков по вертикали вокруг игрока. Когда моб имеет линию видимости к игроку (`canSee(player)` возвращает true), он выделяется:

- **Сторона клиента**: Белый контур появляется вокруг моба
- **Сторона сервера**: Моб светится эффектом свечения; эффект обновляется, пока моб вас видит, и спадает примерно через 2 секунды после потери видимости
- **HUD**: На экране показываются имя ближайшего моба и расстояние до него в блоках

Это создаёт способность вроде «Чувства Паука», оповещая вас о близких угрозах, которые знают о вашем присутствии.

### Установка

#### Установка для игрока

1. Скачайте последний релиз из [GitHub Releases](https://github.com/Nort8985/SpiderSense-1.21.9/releases)
2. Поместите .jar файл в папку Minecraft `mods`
3. Убедитесь, что у вас установлен Fabric Loader
4. Запустите Minecraft с Fabric

#### Зависимости

- Minecraft 1.21.11
- [Fabric Loader](https://fabricmc.net/use/) >= 0.17.3 (сборка и проверка с 0.20.1)
- Fabric API **не** требуется

### Сборка из исходного кода

Если вы хотите собрать мод самостоятельно:

```bash
git clone https://github.com/Nort8985/SpiderSense-1.21.9.git
cd SpiderSense-1.21.9
./gradlew build
```

Собранный .jar будет в `build/libs/`.

Собрано с [Fabric Loom](https://fabricmc.net/develop/) 1.13.3, Yarn mappings `1.21.11+build.6`, Java 21.

## Автор

- **Nort8985**
- **Лицензия**: MIT License (см. файл [LICENSE](LICENSE))

## Вклад

Не стесняйтесь открывать issues или pull requests, если у вас есть предложения или вы нашли баги!

## Changelog

### v1.1.0+1.21.11
- Ported to Minecraft 1.21.11 (Yarn `1.21.11+build.6`, Loader 0.20.1, Loom 1.13.3)
- Server-side glowing now refreshes a short effect (2s) instead of spamming a 60-second effect every tick
- Fixed `fabric.mod.json`: icon moved to the correct `assets/spidersense/` namespace, `sources` link now points to the real repository, version is injected from the Gradle project version
- Added `fabricloader >= 0.17.3` and pinned `minecraft ~1.21.11` dependency ranges
- `compatibilityLevel` of the mixins config bumped to JAVA_21
- Added the MIT `LICENSE` file (matches the `license` field and the README)
- Untracked build artifacts (`.gradle/`, `build/`, `.idea/`, `run/`) from Git and replaced `.gitignore`
- README rewritten to match the actual behaviour (32×16×32 scan box instead of the contradictory "20/8 blocks" claims); Fabric API is no longer listed as required

### v1.0.7
- HUD overlay now displays the specific mob type name

### v1.0.6
- Changed detection radius to 16 blocks

### v1.0.5
- Updated to 1.21.9
