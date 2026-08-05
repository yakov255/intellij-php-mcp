<!-- Keep a Changelog guide -> https://keepachangelog.com -->

# intellij-php-mcp Changelog

## [1.1.0] - 2026-08-05
### Added
- MCP tool `search_symbol` — fuzzy search for classes, interfaces, traits by partial name (query, `types` and `namespace` filters)
- MCP tool `rename_class` — rename class/interface/trait with all references updated
- MCP tool `move_class` — move class/interface/trait to another namespace, file relocated to match PSR-4
- Short name resolution for interfaces and traits via `resolveByAllNames`
- E2E test suite: real rename/move with `dryRun=false`, on-disk checks and automatic restore
- Test suite expanded from 18 to 42 tests in 10 groups
- `test-project/src/Util/MathHelper.php` — dedicated class for rename/move testing

### Fixed
- `rename_class`/`move_class` returned `success=true` without applying changes (file rename and move now actually performed)
- `search_symbol` not registered on MCP framework 2026.1 — `types` param switched from `List<String>?` to comma-separated string
- `search_symbol` namespace filter ignored leading backslash in FQCN
- Compatibility with future IDE versions: `untilBuild` extended to `299.*` (covers 2026.2+ through 2029.x)

## [1.0.0] - 2026-06-29
### Added
- MCP tool `find_usages` — search all usages of a PHP symbol
- MCP tool `find_definition` — locate symbol declaration
- MCP tool `find_implementations` — find classes implementing an interface
- MCP tool `inspect_php_file` — view public contract of a PHP file
- Per-project concurrency lock for heavy find operations
- Symbol resolution with FQCN, short name, and member syntax support
- Trait support via `getTraitsByFQN` fallback
- `test-mcp.sh` and `run-tests.sh` scripts
- Automated test suite (18 tests in 6 groups)
- AGENTS.md documentation for AI agents

### Fixed
- Invalid JSON escaping for backslash-containing symbols in test script
- IDE freeze when AI agent sends multiple concurrent find calls
