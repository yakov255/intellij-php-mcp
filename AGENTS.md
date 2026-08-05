# Project Context for AI Agents

## intellij-php-mcp

MCP-сервер плагин для IntelliJ IDEA Ultimate / PhpStorm, который через протокол MCP (Model Context Protocol) предоставляет AI-агентам инструменты анализа PHP-кода: поиск использований, определение символов, поиск реализаций интерфейсов, инспекцию контрактов и анализ ошибок.

## Архитектура

IntelliJ Platform Plugin на Kotlin. Gradle-сборка.

```
src/main/kotlin/com/github/yakov255/intellijphpmcp/mcp/
├── PhpToolset.kt                  # Точка входа MCP — @McpTool методы + результат DTO
├── PhpFindUsagesService.kt        # Сервис: разрешение символов, поиск usages/definition/implementations
├── PhpContractInspectorService.kt # Сервис: инспекция публичного контракта PHP-файла
├── PhpRefactoringService.kt       # Сервис: rename/move class, interface, trait
└── PhpSymbolSearchService.kt      # Сервис: fuzzy-поиск символов по имени
```

Связка: плагин регистрирует `McpToolset` (PhpToolset) в `plugin.xml`. MCP-сервер (com.intellij.mcpServer) принимает JSON-RPC вызовы и диспатчит их в инструменты. Каждый инструмент разрешает проект через `projectPath`, получает сервис и делегирует логику.

## Доступные MCP-инструменты

| Инструмент | Описание | Сервис |
|---|---|---|
| `find_usages` | Поиск всех использований символа (класс, метод `::method`, поле `::$field`, интерфейс, трейт) | `PhpFindUsagesService` |
| `find_definition` | Поиск объявления символа (файл, строка, колонка, текст строки) | `PhpFindUsagesService` |
| `find_implementations` | Поиск классов, реализующих интерфейс или наследующих класс | `PhpFindUsagesService` |
| `inspect_php_file` | Публичный контракт PHP-файла (только public, тела заменены на `;`) | `PhpContractInspectorService` |
| `search_symbol` | Fuzzy-поиск символов (класс, интерфейс, трейт) по части имени | `PhpSymbolSearchService` |
| `rename_class` | Переименование класса/интерфейса/трейта с обновлением всех ссылок | `PhpFindUsagesService` + `PhpRefactoringService` |
| `move_class` | Перемещение класса/интерфейса/трейта в другой namespace | `PhpFindUsagesService` + `PhpRefactoringService` |

Дополнительные инструменты (из состава `com.intellij.mcpServer`): `get_file_problems`, `get_project_dependencies`, `get_project_modules`, `rename_refactoring`, `search_in_files_by_regex` и др.

## Символ-резолюция (PhpFindUsagesService)

Входная строка `symbol` проходит через `resolveSymbol()`:

| Формат | Алгоритм |
|---|---|
| `\Namespace\Class::method` | Прямой поиск `\Namespace\Class`. Если не найден → NotFound |
| `ShortName::method` | `resolveByAllNames(ShortName)`: `getClassesByName` → `getInterfacesByName` → `getTraitsByName`. 0 → NotFound, 1 → Resolved, 2+ → Ambiguous |
| `\Namespace\Class` | `getClassesByFQN` → `getInterfacesByFQN` → `getTraitsByFQN` (три fallback) |
| `ShortName` | То же, но по короткому имени с резолвингом ambiguous |
| `::method` | Ведущий `::` обрезается, обрабатывается как `ShortName::method` |

Три fallback в `classExists()`: `getClassesByFQN` → `getInterfacesByFQN` → `getTraitsByFQN`. Используется везде: resolveSymbol, findUsages, findDefinition, findImplementations.

## Структура test-project/

```
test-project/
├── public/index.php          # Точка входа — использует все классы
└── src/
    ├── Contract/
    │   └── ServiceInterface.php   # interface ServiceInterface { execute(), getName() }
    ├── Trait/
    │   ├── LoggableTrait.php      # trait { log(), getLogs() }
    │   └── MetricsTrait.php       # trait { getMetrics(), resetMetrics() }
    ├── Service/
    │   ├── AbstractService.php    # abstract class AbstractService { execute(), validate(), sanitize() }
    │   ├── EmailService.php       # extends AbstractService implements ServiceInterface
    │   ├── UserService.php        # implements ServiceInterface, use LoggableTrait
    │   ├── Raketa.php             # use MetricsTrait
    │   └── CoreConfigurator.php   # use MetricsTrait
    ├── Util/
    │   └── MathHelper.php         # простой класс для тестирования rename/move
    └── Model/
        ├── Order.php              # process(ServiceInterface $processor)
        └── User.php               # простой model-класс
```

### Ключевые связи:

- **ServiceInterface** — реализован в `EmailService`, `UserService`. Используется в `Order::process()`
- **MetricsTrait** — используется в `Raketa`, `CoreConfigurator`. Вызывается из `index.php`
- **LoggableTrait** — используется в `UserService`. Вызывается из `index.php`
- **AbstractService** — родитель для `EmailService`. Содержит protected `validate()` и private `sanitize()`

## test-mcp.sh

Скрипт для ручного тестирования MCP-инструментов. Требует запущенный MCP-сервер.

```bash
./test-mcp.sh <symbol>                           # find_usages (по умолчанию)
./test-mcp.sh -t find_definition <symbol>
./test-mcp.sh -t find_implementations <symbol>
./test-mcp.sh -t get_file_problems -a '{"filePath":"..."}'
./test-mcp.sh -t inspect_php_file -a '{"filePath":"..."}'
./test-mcp.sh -t search_symbol -a '{"query":"Service"}'
./test-mcp.sh -t rename_class -a '{"symbol":"\\App\\Service\\EmailService","newName":"NewEmailService"}'
./test-mcp.sh -t move_class -a '{"symbol":"\\App\\Service\\EmailService","newNamespace":"App\\Mail"}'
./test-mcp.sh list                                # список всех инструментов
```

- Порт по умолчанию: 64344 (MCP_PORT)
- Всегда передаёт `projectPath` → `test-project/`
- После исправления: символы с бэкслешами (`\App\...`) корректно экранируются в JSON

## run-tests.sh

Полный автоматический тест-раннер. 42 теста в 10 группах:

| # | Группа | Тестов | Что проверяет |
|---|---|---|---|
| 1 | find_usages | 8 | Трейт-метод (2), класс, интерфейс, несуществующий (2), короткое имя, contextLines |
| 2 | find_definition | 5 | Трейт-метод, класс, интерфейс, несуществующий, поле `::$field` |
| 3 | find_implementations | 3 | ServiceInterface (EmailService + UserService), класс (AbstractService), несуществующий |
| 4 | get_file_problems | 2 | Нормальный файл, несуществующий файл |
| 5 | inspect_php_file | 3 | Класс-контракт, трейт-контракт, несуществующий файл |
| 6 | search_symbol | 4 | Query, фильтр types, фильтр namespace, несуществующий |
| 7 | rename_class | 4 | Класс, интерфейс, трейт (dry-run), несуществующий |
| 8 | move_class | 4 | Класс, интерфейс, трейт (dry-run), несуществующий |
| 9 | E2E rename/move | 8 | Реальные операции (dryRun=false) + проверка файлов на диске + restore |
| 10 | tools/list | 1 | Все инструменты в списке |

```bash
# Перед запуском: убедись, что MCP-сервер запущен
./run-tests.sh
```

## Известные особенности

1. **Трейты не находятся через `getClassesByFQN`**. Для трейтов используется fallback `getTraitsByFQN`. Без него поиск usages/definition методов трейта возвращает пустой результат. Фикс в `findMemberUsages`, `findMemberDefinition`, `findImplementations` и везде, где идёт поиск класса через FQCN.

2. **PSR-4 автозагрузка**: `App\` → `src/`. Пути в результатах всегда относительные (от `project.basePath`).

3. **Символ-резолюция не умеет разрешать методы по `getMethodsByName`**. Методы ищутся только через parent class → `methods` → фильтр по `name`. Если метод не является непосредственным членом класса (например, унаследован), он не будет найден при синтаксисе `::method`.

4. **find_implementations использует `getDirectSubclasses()`** — возвращает только прямых наследников/реализаторов. Для транзитивных используйте `getAllSubclasses()`.

5. **dryRun по умолчанию**: `rename_class` и `move_class` имеют `dryRun=true` по умолчанию — всегда работают в режиме предпросмотра. Чтобы выполнить реальное изменение, передайте `dryRun=false`.

6. **rename/move работают через штатные процессоры PhpStorm**:
   - `rename_class`: `RenameProcessor.run()` + ручное переименование файла (PSR-4) через `VirtualFile.rename` — только если в файле единственный класс.
   - `move_class`: `PhpMoveClassProcessor.run()` с `PhpFileCreationInfo.generateConfiguration` — без конфигурации файла процессор меняет namespace, но не перемещает файл (исключение `secondStepProcess` молча глотается в фоне).
   - ВАЖНО: `phpClass.fqn` включает имя класса (3 сегмента для `App\Util\MathHelper`). В `computeNewFilePath` обязателен `dropLast(1)`, иначе теряется PSR-4 root.

7. **search_symbol**: параметр `types` — строка с запятыми (`"class,trait"`), а не массив: MCP-фреймворк 2026.1 не регистрирует тулы с `List<String>?` параметрами (тул молча пропадает из `tools/list`). Если тул не виден в IDE — проверьте `~/.config/JetBrains/PhpStorm*/options/mcpToolDisallowList.xml`.

8. **ESCAPING**: При вызове `test-mcp.sh` символы с бэкслешами (`\App\...`) корректно экранируются скриптом для JSON. Раньше `\A`, `\S` и т.д. давали invalid JSON (HTTP 400).

9. **Concurrency lock**: `PhpToolset` использует `Mutex.withLock` (kotlinx.coroutines) для сериализации ВСЕХ вызовов MCP инструментов. Гарантирует, что одновременно выполняется только один MCP-запрос — это предотвращает EDT freeze при конкурентных вызовах от AI-агента. Дополнительно, `PhpFindUsagesService` использует `synchronized(heavyOperationLock)` для сериализации тяжёлых операций поиска внутри сервиса.

## Сборка

```bash
./gradlew buildPlugin       # собрать .zip в build/distributions/
./gradlew test              # unit-тесты (Mockito, индексы не нужны)
./gradlew compileKotlin     # только компиляция
```

JAR-файл устанавливается в IDE через Settings → Plugins → ⚙ → Install plugin from disk.
После переустановки требуется перезапуск IDE.
