#!/usr/bin/env python3
"""Static boundary gate for A-owned Compose features (no third-party packages)."""
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[1] / "src/main/kotlin/com/emptor/app"
UI = ROOT / "ui"
features = ("decision", "materials", "session")
violations = []

for name in features:
    for source in (UI / name).glob("*.kt"):
        code = source.read_text(encoding="utf-8")
        for other in features:
            if other != name and re.search(
                rf"^import com\.emptor\.app\.ui\.{other}(?:\.|\s)",
                code, re.MULTILINE
            ):
                violations.append(f"{source.name}: feature {name} imports feature {other}")
        if source.name.endswith("PreviewItems.kt"):
            continue
        if re.search(r"由\s*[ABCD]\s*组|[ABCD]\s*组负责|[ABCD]\s*组接入", code):
            violations.append(f"{source}: developer ownership leaked into production UI")
        if re.search(r"^import .*\.navigation\.(?:AppNavigator|AppPage)", code, re.MULTILINE):
            violations.append(f"{source}: feature route directly depends on shell navigation")

navigator = (UI / "navigation/AppNavigator.kt").read_text(encoding="utf-8")
if "import com.emptor.engine.api" in navigator:
    violations.append("AppNavigator depends on EngineApi domain models")
shell = (UI / "DecisionApp.kt").read_text(encoding="utf-8")
if "import com.emptor.engine.api" in shell or "EngineResult" in shell:
    violations.append("App shell contains business API handling")
if "ApplicationInfo.FLAG_DEBUGGABLE" not in shell:
    violations.append("Design workbench entry is not debug-gated")
if not (UI / "design/ProductionComponentShowcase.kt").exists():
    violations.append("Missing isolated preview of production components")

if violations:
    print("FAIL feature boundaries:")
    for item in violations:
        print(" -", item)
    sys.exit(1)
print("PASS: three independent features; production copy separate from debug workbench; shell and navigation contain no EngineApi.")
