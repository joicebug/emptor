#!/usr/bin/env python3
"""Static boundary gate for A-owned Compose features (no third-party packages)."""
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[1] / "src/main/kotlin/com/emptor/app"
UI = ROOT / "ui"
features = ("decision", "materials", "session", "dialogue", "products")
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
# The production shell may observe the typed terminal JobState to refresh views;
# it must not invoke EngineApi or interpret business results itself.
for imported in re.findall(r"^import com\.emptor\.engine\.api\.(\w+)", shell, re.MULTILINE):
    if imported not in ("JobState", "AnalysisPhase", "MaterialInfo"):
        violations.append(f"App shell imports business API type {imported}")
if "EngineResult" in shell or "EngineApi" in shell:
    violations.append("App shell contains business API handling")
# The old debug workbench was intentionally removed in v0.9; do not require it
# back. Check the new production route and no runtime fixtures instead.
for source in (ROOT / "ui").rglob("*.kt"):
    code = source.read_text(encoding="utf-8")
    if re.search(r"\b(?:FixtureEngineApi|AwaitingEngineApi|ProductionComponentShowcase|MultiProductNotice)\b", code):
        violations.append(f"{source.name}: obsolete preview, fixture or notice in production")
if "MainTab.MATERIALS" in shell or "FullScreenFeatureDrawer(" in shell:
    violations.append("Obsolete global material tab or full-screen drawer still mounted")

if violations:
    print("FAIL feature boundaries:")
    for item in violations:
        print(" -", item)
    sys.exit(1)
print("PASS: independent features, no production fixtures or obsolete global drawer, no direct EngineApi handling in shell.")
