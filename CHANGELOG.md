<!-- Keep a Changelog guide -> https://keepachangelog.com -->

# intellij-php-mcp Changelog

## [Unreleased]
### Changed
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
