# Публикация 1.21.11-фиксов: main, сборки, релизы

## Что уже сделано из этой песочницы

Только **SpiderSense-1.21.9**: там полный доступ на запись.

* ветка `arena/d04ef8cf-spidersense-1-21-9` → PR → `main` (см. ниже, как слить и выпустить);
* добавлены `.github/workflows/build.yml` и `release.yml` (репо вообще без CI), докоммичен
  отсутствовавший `gradle/wrapper/gradle-wrapper.jar` — без него чистый клон не собирался;
* CI подтвердил: `./gradlew build` (compileJava + test + remapJar) — **BUILD SUCCESSFUL**;
* версия `1.1.1+1.21.11` (1.1.0 уже выпущена).

## Почему остальные четыре — не отсюда

Учётные данные в песочнице — это прокси-токен Arena, ограниченный текущим репозиторием:

```
gh api -X POST repos/Nort8985/Baritone/git/refs  →  403 Resource not accessible by integration
git push origin arena/1.21.11-fixes              →  403 Permission to Nort8985/Baritone.git denied
```

При этом `GET repos/Nort8985/<repo>` показывает `push=true admin=true`, потому что описывает
права самого аккаунта, а не токена. Доступ на чтение есть, на запись — нет. Поэтому для
Baritone / BuildVision / ChestFound / SpiderSense-1.21.9-PRO подготовлены **готовые к применению
коммиты** и скрипт, который запускаете вы со своим токеном.

Локально в `vendor/<Repo>` эти коммиты уже сделаны (ветка `arena/1.21.11-fixes`, автор
`Nort8985 <assasin22052007@gmail.com>`), но запушить их отсюда нельзя, поэтому они выгружены
патчами.

## Патчи

`audit/patches/` — `git format-patch`, то есть **коммит целиком**: сообщение, автор, дата,
diff. Проверено на актуальных `main` с GitHub (не на локальных копиях):

| файл | чистый `git apply --check` на main | коммит после `git am` |
|---|---|---|
| `Baritone-1.21.11-fixes.patch` | ✅ `bcec104` | `ff7beac` |
| `BuildVision-1.21.11-fixes.patch` | ✅ `ded759b` | `3a148d6` |
| `ChestFound-1.21.11-fixes.patch` | ✅ `992f202` | `7835451` |
| `SpiderSense-1.21.9-PRO-1.21.11-fixes.patch` | ✅ `4f076d3` | `047a000` |

## Одной командой

```bash
gh auth status                     # нужен токен с записью во все 4 репо
bash audit/publish.sh --check      # только проверка: клонирует main, применяет патч, ничего не пушит
bash audit/publish.sh              # git am → push main → тег/dispatch релиза → ожидание CI
bash audit/publish.sh --no-release ChestFound   # один репо, только main
```

Что он делает для каждого репо и почему именно так (схемы взяты из их же `.github/workflows`):

| репо | в main | как выходит релиз |
|---|---|---|
| Baritone | `git am` + push | тег `v1.0.4` → `release.yml` (on `v*`); сам push в main дополнительно обновляет релиз `latest` |
| BuildVision | `git am` + push | тег `v1.0.5` → `release.yml`, берёт `docs/release-notes-1.0.5.md` (есть в патче) |
| ChestFound | `git am` + push | `gh workflow run build.yml -f release_tag=v1.0.4` — релиз создаёт сам workflow |
| SpiderSense-1.21.9-PRO | `git am` + push | `gh workflow run release.yml` (запускается только с main), собирает и публикует `v1.1.1+1.21.11` |

Скрипт ничего не перетирает: нет force-push, нет переписывания истории; если патч не лёг на
текущий `main`, репо пропускается и помечается в сводке.

## SpiderSense-1.21.9 вручную (здесь я это сделал сам)

```bash
gh pr merge 2 --repo Nort8985/SpiderSense-1.21.9 --squash
gh workflow run release.yml --repo Nort8985/SpiderSense-1.21.9 --ref main -f tag='v1.1.1+1.21.11'
gh run watch                                          # или: gh release view v1.1.1+1.21.11
```

## Версии

Во всех пяти версия поднята, потому что старые теги уже выпущены:
`SpiderSense 1.1.1+1.21.11`, `PRO 1.1.1+1.21.11`, `ChestFound 1.0.4`, `BuildVision 1.0.5`,
`Baritone 1.0.4`.

## Чего по-прежнему нет

Ни один из пяти мо́дов не был запущен в игре. CI подтверждает только компиляцию, unit-тесты и
то, что mixin-конфиг и refmap попали в jar. Ручные проверки из `REPORT.md` (раздел 8) обязательны.
