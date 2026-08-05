#!/usr/bin/env bash
set -euo pipefail

MCP_SH="$(cd "$(dirname "$0")" && pwd)/test-mcp.sh"
PROJECT_DIR="$(cd "$(dirname "$0")/test-project" && pwd)"
PASS=0
FAIL=0
TOTAL=0

RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
CYAN='\033[1;36m'
NC='\033[0m'

cleanup() {
    rm -f /tmp/mcp_test_*.json /tmp/mcp_test_*.txt
}
trap cleanup EXIT

# ── Helpers ──────────────────────────────────────────────────────────────────

call_tool() {
    local out_file
    out_file=$(mktemp /tmp/mcp_test_XXXXXX.json)
    "$MCP_SH" --raw "$@" > "$out_file" 2>/dev/null || true
    echo "$out_file"
}

extract_json() {
    local file="$1"
    grep -oP 'data: \{"id":[0-9]+.*' "$file" | tail -1 | sed 's/^data: //' || echo ""
}

assert_json() {
    local json="$1" py_expr="$2"
    local tmp_json
    tmp_json=$(mktemp /tmp/mcp_test_XXXXXX.json)
    echo "$json" > "$tmp_json"
    python3 -c "
import json, sys
data = json.load(open(sys.argv[1]))
exec(sys.argv[2])
" "$tmp_json" "$py_expr" 2>&1
    local rc=$?
    rm -f "$tmp_json"
    return $rc
}

# Builds MCP tool arguments JSON with projectPath injected automatically
mcp_args() {
    local json="$1"
    echo "${json%\}}"',"projectPath":"'"$PROJECT_DIR"'"}'
}

# ── Test runner ──────────────────────────────────────────────────────────────

run() {
    local name="$1"
    local py_check="$2"
    shift 2

    TOTAL=$((TOTAL + 1))
    echo -n "  [$TOTAL] $name ... "

    local out_file json
    out_file=$(call_tool "$@")
    json=$(extract_json "$out_file")
    rm -f "$out_file"

    if [ -z "$json" ]; then
        echo -e "${RED}FAIL${NC} (no response)"
        FAIL=$((FAIL + 1))
        return
    fi

    if assert_json "$json" "$py_check"; then
        echo -e "${GREEN}PASS${NC}"
        PASS=$((PASS + 1))
    else
        local reason
        reason=$(echo "$json" | python3 -c "
import json, sys
d = json.load(sys.stdin)
r = d.get('result', {})
s = r.get('structuredContent', {})
e = s.get('error', '')
print(e or 'assertion failed')
" 2>/dev/null || echo "parse error")
        echo -e "${RED}FAIL${NC} ($reason)"
        FAIL=$((FAIL + 1))
    fi
}

# ── Test suites ──────────────────────────────────────────────────────────────

suite_header() {
    echo ""
    echo -e "${YELLOW}━━━ $1 ━━━${NC}"
}

# ═══════════════════════════════════════════════════════════════════════════════
#  find_usages
# ═══════════════════════════════════════════════════════════════════════════════

suite_header "find_usages"

run "Trait method via class" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
usages = sc.get("usages", [])
assert len(usages) >= 3, f"expected >=3 usages, got {len(usages)}"
files = [u.get("file", "") or u.get("relativePath", "") for u in usages]
assert any("Raketa" in f for f in files), f"Raketa not in {files}"
assert any("CoreConfigurator" in f for f in files), f"CoreConfigurator not in {files}"
' '\App\Trait\MetricsTrait::getMetrics'

run "Trait method via class (LoggableTrait)" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
usages = sc.get("usages", [])
assert len(usages) >= 1, f"expected >=1 usages, got {len(usages)}"
files = [u.get("file", "") or u.get("relativePath", "") for u in usages]
assert any("index.php" in f for f in files), f"index.php not in {files}"
' '\App\Trait\LoggableTrait::getLogs'

run "Class" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
usages = sc.get("usages", [])
assert len(usages) >= 2, f"expected >=2 usages, got {len(usages)}"
files = [u.get("file", "") or u.get("relativePath", "") for u in usages]
assert any("Order.php" in f for f in files), f"Order.php not in {files}"
' '\App\Service\EmailService'

run "Interface" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
usages = sc.get("usages", [])
assert len(usages) >= 3, f"expected >=3 usages, got {len(usages)}"
files = [u.get("file", "") or u.get("relativePath", "") for u in usages]
assert any("EmailService" in f for f in files), f"EmailService not in {files}"
assert any("UserService" in f for f in files), f"UserService not in {files}"
assert any("Order.php" in f for f in files), f"Order.php not in {files}"
' '\App\Contract\ServiceInterface'

run "Non-existent symbol" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
usages = sc.get("usages", [])
assert len(usages) == 0, f"expected 0 usages, got {len(usages)}"
' '\App\NoSuchClass'

run "Non-existent trait method" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
usages = sc.get("usages", [])
assert len(usages) == 0, f"expected 0 usages, got {len(usages)}"
' '\App\Trait\MetricsTrait::noSuchMethod'

run "Short name trait method (no backslashes)" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
usages = sc.get("usages", [])
assert len(usages) >= 3, f"expected >=3 usages, got {len(usages)}"
files = [u.get("file", "") or u.get("relativePath", "") for u in usages]
assert any("Raketa" in f for f in files), f"Raketa not in {files}"
assert any("CoreConfigurator" in f for f in files), f"CoreConfigurator not in {files}"
' 'MetricsTrait::getMetrics'

run "Usages with context lines" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
usages = sc.get("usages", [])
assert len(usages) >= 2, f"expected >=2 usages, got {len(usages)}"
assert any(u.get("contextBefore") for u in usages), "expected contextBefore in some usage"
assert any(u.get("contextAfter") for u in usages), "expected contextAfter in some usage"
' -t find_usages -a "$(mcp_args '{"symbol":"\\App\\Service\\EmailService","contextLines":1}')"

# ═══════════════════════════════════════════════════════════════════════════════
#  find_definition
# ═══════════════════════════════════════════════════════════════════════════════

suite_header "find_definition"

run "Trait method definition" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
assert "error" not in sc, "error: {}".format(sc.get("error"))
file = sc.get("file", "")
assert file != "", "expected a definition file"
assert "MetricsTrait.php" in file, f"expected MetricsTrait.php, got {file}"
' -t find_definition '\App\Trait\MetricsTrait::getMetrics'

run "Class definition" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
assert "error" not in sc, "error: {}".format(sc.get("error"))
file = sc.get("file", "")
assert file != "", "expected a definition file"
assert "EmailService.php" in file, f"expected EmailService.php, got {file}"
' -t find_definition '\App\Service\EmailService'

run "Interface definition" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
assert "error" not in sc, "error: {}".format(sc.get("error"))
file = sc.get("file", "")
assert file != "", "expected a definition file"
assert "ServiceInterface.php" in file, f"expected ServiceInterface.php, got {file}"
' -t find_definition '\App\Contract\ServiceInterface'

run "Non-existent definition" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
usages = sc.get("usages", [])
assert len(usages) == 0, f"expected 0 definitions, got {len(usages)}"
' -t find_definition '\App\NoSuchClass'

run "Field definition" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
assert "error" not in sc, "error: {}".format(sc.get("error"))
file = sc.get("file", "")
assert file != "", "expected a definition file"
assert "User.php" in file, f"expected User.php, got {file}"
' -t find_definition '\App\Model\User::$displayName'

# ═══════════════════════════════════════════════════════════════════════════════
#  find_implementations
# ═══════════════════════════════════════════════════════════════════════════════

suite_header "find_implementations"

run "Interface implementations" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
assert "error" not in sc, "error: {}".format(sc.get("error"))
implementations = sc.get("implementations", [])
assert len(implementations) >= 2, f"expected >=2 implementations, got {len(implementations)}"
fqcns = [u.get("fqcn", "") for u in implementations]
files = [u.get("file", "") or u.get("relativePath", "") for u in implementations]
assert any("EmailService" in f for f in files), f"EmailService not in {files}"
assert any("UserService" in f for f in files), f"UserService not in {files}"
' -t find_implementations '\App\Contract\ServiceInterface'

run "Non-existent implementations" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
implementations = sc.get("implementations", [])
assert len(implementations) == 0, f"expected 0 implementations, got {len(implementations)}"
' -t find_implementations '\App\NoSuchClass'

run "Class implementations (AbstractService)" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
assert "error" not in sc, "error: {}".format(sc.get("error"))
implementations = sc.get("implementations", [])
assert len(implementations) >= 1, f"expected >=1 implementation, got {len(implementations)}"
files = [u.get("file", "") or u.get("relativePath", "") for u in implementations]
assert any("EmailService" in f for f in files), f"EmailService not in {files}"
' -t find_implementations '\App\Service\AbstractService'

# ═══════════════════════════════════════════════════════════════════════════════
#  get_file_problems
# ═══════════════════════════════════════════════════════════════════════════════

suite_header "get_file_problems"

run "File with no problems" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
assert "error" not in sc, "error: {}".format(sc.get("error"))
problems = sc.get("problems", [])
' -t get_file_problems -a '{"filePath":"src/Service/Raketa.php"}'

run "Non-existent file" '
result = data.get("result", {})
is_error = result.get("isError", False)
assert is_error, "expected error for non-existent file"
' -t get_file_problems -a '{"filePath":"src/NoSuchFile.php"}'

# ═══════════════════════════════════════════════════════════════════════════════
#  inspect_php_file
# ═══════════════════════════════════════════════════════════════════════════════

suite_header "inspect_php_file"

run "Class contract" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
assert "error" not in sc, "error: {}".format(sc.get("error"))
contract = sc.get("contractText", "")
assert "function execute" in contract, f"missing execute in contract"
assert "function getName" in contract, f"missing getName in contract"
' -t inspect_php_file -a "$(mcp_args '{"filePath":"src/Service/EmailService.php"}')"

run "Trait contract" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
assert "error" not in sc, "error: {}".format(sc.get("error"))
contract = sc.get("contractText", "")
assert "function getMetrics" in contract, f"missing getMetrics in contract"
' -t inspect_php_file -a "$(mcp_args '{"filePath":"src/Trait/MetricsTrait.php"}')"

run "Non-existent file for inspect" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
error = sc.get("error", "")
assert error != "", "expected error for non-existent file"
' -t inspect_php_file -a "$(mcp_args '{"filePath":"src/NoSuchFile.php"}')"

# ═══════════════════════════════════════════════════════════════════════════════
#  search_symbol
# ═══════════════════════════════════════════════════════════════════════════════

suite_header "search_symbol"

run "Search by query" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
symbols = sc.get("symbols", [])
fqcns = [s.get("fqcn", "") for s in symbols]
assert len(symbols) >= 4, f"expected >=4 symbols, got {len(symbols)}"
assert any("EmailService" in f for f in fqcns), f"EmailService not in {fqcns}"
assert any("UserService" in f for f in fqcns), f"UserService not in {fqcns}"
assert any("ServiceInterface" in f for f in fqcns), f"ServiceInterface not in {fqcns}"
' -t search_symbol -a "$(mcp_args '{"query":"Service"}')"

run "Search with types filter" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
symbols = sc.get("symbols", [])
types = [s.get("type", "") for s in symbols]
assert len(symbols) >= 2, f"expected >=2 traits, got {len(symbols)}"
assert all(t == "trait" for t in types), f"non-trait results: {types}"
assert any("MetricsTrait" in s.get("fqcn", "") for s in symbols), "MetricsTrait not found"
assert any("LoggableTrait" in s.get("fqcn", "") for s in symbols), "LoggableTrait not found"
' -t search_symbol -a "$(mcp_args '{"query":"Trait","types":"trait"}')"

run "Search with namespace filter" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
symbols = sc.get("symbols", [])
fqcns = [s.get("fqcn", "").lstrip("\\") for s in symbols]
assert len(symbols) >= 3, f"expected >=3 symbols, got {len(symbols)}"
assert all(f.startswith("App\\Service") for f in fqcns), f"outside namespace: {fqcns}"
assert any("EmailService" in f for f in fqcns), "EmailService not found"
assert any("AbstractService" in f for f in fqcns), "AbstractService not found"
assert any("UserService" in f for f in fqcns), "UserService not found"
' -t search_symbol -a "$(mcp_args '{"query":"Service","namespace":"App\\Service"}')"

run "Search non-existent" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
symbols = sc.get("symbols", [])
assert len(symbols) == 0, "expected 0 symbols, got " + str([s.get("fqcn") for s in symbols])
' -t search_symbol -a "$(mcp_args '{"query":"ZxQvNoSuchSymbol"}')"

# ═══════════════════════════════════════════════════════════════════════════════
#  rename_class
# ═══════════════════════════════════════════════════════════════════════════════

suite_header "rename_class"

run "Dry-run rename class" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
assert sc.get("success") == True, ("expected success, got error: " + str(sc.get("error")))
assert sc.get("oldFqcn") == "App\\Service\\EmailService", ("wrong oldFqcn: " + str(sc.get("oldFqcn")))
assert "NewEmailService" in sc.get("newFqcn", ""), ("newFqcn missing NewEmailService: " + str(sc.get("newFqcn")))
' -t rename_class -a "$(mcp_args '{"symbol":"\\App\\Service\\EmailService","newName":"NewEmailService"}')"

run "Dry-run rename class (non-existent)" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
assert sc.get("success") == False, "expected failure for non-existent symbol"
assert sc.get("error", "") != "", "expected error message"
' -t rename_class -a "$(mcp_args '{"symbol":"\\App\\NoSuchClass","newName":"Bogus"}')"

run "Dry-run rename interface" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
assert sc.get("success") == True, ("expected success, got error: " + str(sc.get("error")))
assert sc.get("oldFqcn") == "App\\Contract\\ServiceInterface", ("wrong oldFqcn: " + str(sc.get("oldFqcn")))
' -t rename_class -a "$(mcp_args '{"symbol":"\\App\\Contract\\ServiceInterface","newName":"ServiceInterfaceNew"}')"

run "Dry-run rename trait" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
assert sc.get("success") == True, ("expected success, got error: " + str(sc.get("error")))
assert sc.get("oldFqcn") == "App\\Trait\\MetricsTrait", ("wrong oldFqcn: " + str(sc.get("oldFqcn")))
' -t rename_class -a "$(mcp_args '{"symbol":"\\App\\Trait\\MetricsTrait","newName":"MetricsTraitNew"}')"

# ═══════════════════════════════════════════════════════════════════════════════
#  move_class
# ═══════════════════════════════════════════════════════════════════════════════

suite_header "move_class"

run "Dry-run move class to new namespace" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
assert sc.get("success") == True, ("expected success, got error: " + str(sc.get("error")))
assert sc.get("oldFqcn") == "App\\Service\\EmailService", ("wrong oldFqcn: " + str(sc.get("oldFqcn")))
assert sc.get("newNamespace") == "App\\Mail", ("wrong newNamespace: " + str(sc.get("newNamespace")))
assert sc.get("newFile", "") != "", "expected newFile path"
' -t move_class -a "$(mcp_args '{"symbol":"\\App\\Service\\EmailService","newNamespace":"App\\Mail"}')"

run "Dry-run move class (non-existent)" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
assert sc.get("success") == False, "expected failure for non-existent symbol"
assert sc.get("error", "") != "", "expected error message"
' -t move_class -a "$(mcp_args '{"symbol":"\\App\\NoSuchClass","newNamespace":"App\\Bogus"}')"

run "Dry-run move interface" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
assert sc.get("success") == True, ("expected success, got error: " + str(sc.get("error")))
assert sc.get("oldFqcn") == "App\\Contract\\ServiceInterface", ("wrong oldFqcn: " + str(sc.get("oldFqcn")))
assert sc.get("newNamespace") == "App\\Contracts", ("wrong newNamespace: " + str(sc.get("newNamespace")))
' -t move_class -a "$(mcp_args '{"symbol":"\\App\\Contract\\ServiceInterface","newNamespace":"App\\Contracts"}')"

run "Dry-run move trait" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
assert sc.get("success") == True, ("expected success, got error: " + str(sc.get("error")))
assert sc.get("oldFqcn") == "App\\Trait\\MetricsTrait", ("wrong oldFqcn: " + str(sc.get("oldFqcn")))
assert sc.get("newNamespace") == "App\\Traits", ("wrong newNamespace: " + str(sc.get("newNamespace")))
' -t move_class -a "$(mcp_args '{"symbol":"\\App\\Trait\\MetricsTrait","newNamespace":"App\\Traits"}')"

# ═══════════════════════════════════════════════════════════════════════════════
#  E2E: rename_class / move_class (dryRun=false, реальные изменения + restore)
# ═══════════════════════════════════════════════════════════════════════════════

suite_header "E2E rename/move (dryRun=false)"

check_disk() {
    local desc="$1" path="$2"
    TOTAL=$((TOTAL + 1))
    if [ -f "$path" ]; then
        echo -e "  $desc ... ${GREEN}PASS${NC}"
        PASS=$((PASS + 1))
    else
        echo -e "  $desc ... ${RED}FAIL${NC} (file not found: $path)"
        FAIL=$((FAIL + 1))
    fi
}

run "E2E move class to new namespace" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
assert sc.get("success") == True, ("move failed: " + str(sc.get("error")))
assert sc.get("newFile", "") == "src/Helper/MathHelper.php", ("unexpected newFile: " + str(sc.get("newFile")))
' -t move_class -a "$(mcp_args '{"symbol":"\\App\\Util\\MathHelper","newNamespace":"App\\Helper","dryRun":false}')"

check_disk "  E2E move: file moved on disk" "$PROJECT_DIR/src/Helper/MathHelper.php"

run "E2E restore after move" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
assert sc.get("success") == True, ("restore failed: " + str(sc.get("error")))
assert sc.get("newFile", "") == "src/Util/MathHelper.php", ("unexpected restore newFile: " + str(sc.get("newFile")))
' -t move_class -a "$(mcp_args '{"symbol":"\\App\\Helper\\MathHelper","newNamespace":"App\\Util","dryRun":false}')"

check_disk "  E2E restore: file back on disk" "$PROJECT_DIR/src/Util/MathHelper.php"

run "E2E rename class with file rename" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
assert sc.get("success") == True, ("rename failed: " + str(sc.get("error")))
assert "MathUtil" in sc.get("newFqcn", ""), ("unexpected newFqcn: " + str(sc.get("newFqcn")))
' -t rename_class -a "$(mcp_args '{"symbol":"\\App\\Util\\MathHelper","newName":"MathUtil","dryRun":false}')"

check_disk "  E2E rename: new file exists" "$PROJECT_DIR/src/Util/MathUtil.php"

run "E2E restore after rename" '
result = data.get("result", {})
sc = result.get("structuredContent", {})
assert sc.get("success") == True, ("restore failed: " + str(sc.get("error")))
assert "MathHelper" in sc.get("newFqcn", ""), ("unexpected restore newFqcn: " + str(sc.get("newFqcn")))
' -t rename_class -a "$(mcp_args '{"symbol":"\\App\\Util\\MathUtil","newName":"MathHelper","dryRun":false}')"

check_disk "  E2E restore: original file back" "$PROJECT_DIR/src/Util/MathHelper.php"

# ═══════════════════════════════════════════════════════════════════════════════
#  tools/list
# ═══════════════════════════════════════════════════════════════════════════════

suite_header "tools/list"

run "List all tools" '
result = data.get("result", {})
tools = result.get("tools", [])
names = [t.get("name", "") for t in tools]
assert len(tools) >= 8, f"expected >=8 tools, got {len(tools)}"
assert "find_usages" in names, f"find_usages not in {names}"
assert "find_definition" in names, f"find_definition not in {names}"
assert "find_implementations" in names, f"find_implementations not in {names}"
assert "get_file_problems" in names, f"get_file_problems not in {names}"
assert "inspect_php_file" in names, f"inspect_php_file not in {names}"
assert "search_symbol" in names, f"search_symbol not in {names}"
assert "rename_class" in names, f"rename_class not in {names}"
assert "move_class" in names, f"move_class not in {names}"
' list

# ═══════════════════════════════════════════════════════════════════════════════
#  Summary
# ═══════════════════════════════════════════════════════════════════════════════

echo ""
echo -e "${YELLOW}════════════════════════════════════════════${NC}"
echo -e "  Total:  $TOTAL"
echo -e "  Pass:   ${GREEN}$PASS${NC}"
echo -e "  Fail:   ${RED}$FAIL${NC}"
echo -e "${YELLOW}════════════════════════════════════════════${NC}"

if [ "$FAIL" -gt 0 ]; then
    exit 1
fi
