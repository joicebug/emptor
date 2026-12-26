"""Score one raw TSV per method, one line per fixture: filename, ms, recognized lines joined by |."""
import sys
from pathlib import Path
from statistics import median
from render import PAGES, ROOT

def score(path: Path) -> None:
    raw = {}
    for line in path.read_text(encoding="utf-8-sig").splitlines():
        name, ms, text = line.split("\t", 2)
        if name in raw or int(ms) < 0:
            raise ValueError(line)
        raw[name] = int(ms), ["".join(part.split()) for part in text.split("|")]
    expected = {f"{i:02}.png": page[-1].split("|") for i, page in enumerate(PAGES, 1)}
    if raw.keys() != expected.keys():
        raise ValueError("需要同一套十张样本且每张仅一条记录")
    correct = complete = 0
    for name, targets in expected.items():
        ms, items = raw[name]
        missed = [t for t in targets if not any(t in item for item in items)]
        correct += len(targets) - len(missed)
        complete += not missed
        print(name, ms, "未命中", *missed)
    times = [row[0] for row in raw.values()]
    print(path.name, "字段", correct, "/",sum(map(len,expected.values())),
          "整页", complete,"/",len(times),"中位耗时(ms)",median(times),"总耗时(ms)",sum(times))

if __name__ == "__main__":
    for arg in sys.argv[1:] or [ROOT / "api35.tsv"]:
        score(Path(arg))
