#!/usr/bin/env python3
"""契约自检：schema 通过 + fixture 交叉一致。

用法:
    python tools/check_contracts.py

不依赖 App、不联网。任何一处失败都以非零码退出，方便以后接 CI。
"""
from __future__ import annotations

import json
import sys
import unicodedata
from decimal import Decimal, ROUND_HALF_UP
from pathlib import Path

from jsonschema import Draft202012Validator

ROOT = Path(__file__).resolve().parents[1]
CONTRACTS = ROOT / "contracts"
SCHEMAS = CONTRACTS / "schemas"
FIX = CONTRACTS / "fixtures" / "used-camera"
BANNED = ROOT / "prompts" / "rules" / "banned_words.txt"

checks = 0
errors: list[str] = []


def load(path: Path) -> dict:
    return json.loads(path.read_text(encoding="utf-8"))


def norm(text: str) -> str:
    """只允许两种归一化：去空白、全半角统一（项目约定 §5.5）。"""
    return "".join(unicodedata.normalize("NFKC", text).split())


def need(cond: bool, msg: str) -> None:
    global checks
    checks += 1
    if not cond:
        errors.append(msg)


def validate(obj: dict, schema_name: str, label: str) -> None:
    schema = load(SCHEMAS / schema_name)
    validator = Draft202012Validator(schema)
    for err in validator.iter_errors(obj):
        where = "/".join(str(p) for p in err.absolute_path) or "<root>"
        errors.append(f"{label} [{schema_name}] {where}: {err.message}")
    global checks
    checks += 1


def box_ok(box) -> bool:
    if box is None:
        return True
    if not isinstance(box, list) or len(box) != 4:
        return False
    if not all(isinstance(v, (int, float)) and 0 <= v <= 100 for v in box):
        return False
    return box[0] < box[2] and box[1] < box[3]


def in_view(view: dict, quote: str | None) -> bool:
    if not quote:
        return False
    q = norm(quote)
    return any(q and q in norm(item["text"]) for item in view["items"])


def main() -> int:
    session = load(FIX / "session.json")
    sid = session["session_id"]

    bundles = {p.name.split(".")[0]: load(p) for p in sorted((FIX / "materials").glob("*.bundle.json"))}
    views = {p.name.split(".")[0]: load(p) for p in sorted((FIX / "views").glob("*.view.json"))}
    points = {p.name.split(".")[0]: load(p) for p in sorted((FIX / "points").glob("*.points.json"))}
    cps = load(FIX / "confirm_points.json")["confirm_points"]
    findings = load(FIX / "findings.json")["findings"]
    summaries = [load(p) for p in sorted((FIX / "summaries").glob("*.json"))]

    need(len(bundles) == 3, f"期望 3 份 CaptureBundle，实际 {len(bundles)}")
    need(len(views) == 3, f"期望 3 份 View，实际 {len(views)}")
    need(len(points) == 3, f"期望 3 份 point JSON，实际 {len(points)}")

    # ---- ① CaptureBundle ----
    seqs: dict[str, list[int]] = {}
    for mid, b in bundles.items():
        validate(b, "capture_bundle.schema.json", mid)
        need(b["session_id"] == sid, f"{mid}: session_id 与会话不一致")
        seqs.setdefault(b["session_id"], []).append(b["seq"])
        raw = FIX / b["raw_path"]
        if b["source_kind"] in ("IMAGE", "TEXT"):
            need(raw.exists(), f"{mid}: raw_path 不存在 {b['raw_path']}")
        if "screenshot_path" in b:
            need((FIX / b["screenshot_path"]).exists(), f"{mid}: screenshot_path 不存在 {b['screenshot_path']}")
    for s, values in seqs.items():
        need(len(values) == len(set(values)), f"{s}: seq 有重复 {values}")

    # ---- ② View ----
    for mid, v in views.items():
        validate(v, "view.schema.json", mid)
        need(v["material_id"] == mid, f"{mid}: View 的 material_id 与文件名不一致")
        need(mid in bundles, f"{mid}: View 找不到对应材料")
        b = bundles[mid]
        if "page_kind" in v:
            need(
                b.get("page_kind") == v["page_kind"],
                f"{mid}: View.page_kind={v['page_kind']} 与材料 {b.get('page_kind')} 不一致",
            )
        # B04：来源身份同材料同值，View 缺省 OBSERVED，缺省时也必须与材料一致
        need(
            v.get("provenance", "OBSERVED") == b.get("provenance"),
            f"{mid}: View.provenance={v.get('provenance', 'OBSERVED')} "
            f"与材料 {b.get('provenance')} 不一致",
        )
        if v["kind"] == "TEXT":
            need(all(item["box"] is None for item in v["items"]), f"{mid}: TEXT 的 item 不应有坐标")
        else:
            need(v["width"] == b.get("width") and v["height"] == b.get("height"), f"{mid}: View 宽高与材料不一致")

    # ---- ③ point JSON ----
    for mid, pj in points.items():
        validate(pj, "points.schema.json", mid)
        need(pj["material_id"] == mid, f"{mid}: points 的 material_id 与文件名不一致")
        view = views.get(mid)
        need(view is not None, f"{mid}: points 找不到对应 View")
        if view is None:
            continue
        for i, point in enumerate(pj["points"]):
            if point["state"] == "MISSING":
                continue
            need(in_view(view, point["quote"]), f"{mid}/points[{i}]: quote 不是 View 的严格子串：{point['quote']!r}")
            need(box_ok(point["box"]), f"{mid}/points[{i}]: box 非法 {point['box']}")
            # TEXT 材料没有图，box 允许为 null（docs/plan/待决问题.md P1）；其余必须给
            need(
                point["box"] is not None or view["kind"] == "TEXT",
                f"{mid}/points[{i}]: 非 MISSING 的点必须有 box",
            )

    # ---- ④ ConfirmPoint ----
    cp_ids = set()
    for cp in cps:
        validate(cp, "confirm_point.schema.json", cp["point_id"])
        need(cp["session_id"] == sid, f"{cp['point_id']}: session_id 与会话不一致")
        cp_ids.add(cp["point_id"])
        for j, anchor in enumerate(cp["anchors"]):
            mid = anchor["material_id"]
            need(mid in views, f"{cp['point_id']}/anchors[{j}]: 材料 {mid} 没有 View")
            if mid in views:
                need(in_view(views[mid], anchor["quote"]), f"{cp['point_id']}/anchors[{j}]: quote 核不上 {anchor['quote']!r}")
            need(box_ok(anchor["box"]), f"{cp['point_id']}/anchors[{j}]: box 非法 {anchor['box']}")

    # ---- ⑤ GroupTable ----
    gt = load(FIX / "group_table.json")
    dims = ["PRICE", "SHIPPING", "WARRANTY", "RETURNS", "DISPATCH", "INVOICE"]
    validate(gt, "group_table.schema.json", gt["session_id"])
    need(gt["session_id"] == sid, "group_table: session_id 与会话不一致")
    need(
        len(gt["titles"]) == len(gt["group_keys"]),
        f"group_table: titles {len(gt['titles'])} 个、group_keys {len(gt['group_keys'])} 个，长度不一致",
    )
    need([r["dim"] for r in gt["rows"]] == dims, f"group_table: 行顺序应为 {dims}")
    for row in gt["rows"]:
        need(
            len(row["cells"]) == len(gt["group_keys"]),
            f"group_table/{row['dim']}: cells {len(row['cells'])} 个，列 {len(gt['group_keys'])} 个",
        )
        for i, cell in enumerate(row["cells"]):
            if cell["status"] == "PRESENT":
                mid = cell["material_id"]
                need(mid in points, f"group_table/{row['dim']}[{i}]: 出处材料 {mid} 没有 points")
                if mid in points:
                    quotes = [p["quote"] for p in points[mid]["points"] if p.get("quote")]
                    need(
                        cell["quote"] in quotes,
                        f"group_table/{row['dim']}[{i}]: quote {cell['quote']!r} 不在 {mid} 的 points 里",
                    )
                    # E-01：有坐标就必须是合法百分比框，且与 points 上那处对得上；
                    # 对不上说明这格拿了别处的坐标，证据页会画到错误位置。
                    box = cell.get("box")
                    if box is not None:
                        need(box_ok(box), f"group_table/{row['dim']}[{i}]: box 非法 {box}")
                        same = [p["box"] for p in points[mid]["points"]
                                if p.get("quote") == cell["quote"] and p.get("box") is not None]
                        need(
                            not same or box in same,
                            f"group_table/{row['dim']}[{i}]: box {box} 不是 quote 那处的坐标，"
                            f"points 里是 {same}",
                        )
            else:
                need(
                    cell["value"] is None and cell["material_id"] is None
                    and cell["quote"] is None and cell.get("box") is None,
                    f"group_table/{row['dim']}[{i}]: {cell['status']} 必须四项全空，"
                    f"否则「未分析」会被 A 显示成「没写」",
                )

    # ---- ⑥ Precaution（提示层；B 出、D 校验后落盘） ----
    prec_path = FIX / "precaution.json"
    if prec_path.exists():
        prec = load(prec_path)
        validate(prec, "precaution.schema.json", "precaution")
        need(prec["session_id"] == sid, "precaution: session_id 与会话不一致")
        dims = prec["session_dimensions"]
        dim_ids = [d["dim_id"] for d in dims]
        need(len(dim_ids) == len(set(dim_ids)), f"precaution: dim_id 有重复 {dim_ids}")
        need(3 <= len(dims) <= 5, f"precaution: session_dimensions 应为 3–5 条，实际 {len(dims)}")
        group_keys = {g["group_key"] for g in prec["groups"]}
        need("未归类" not in group_keys, "precaution: groups 不应含「未归类」")
        for g in prec["groups"]:
            gk = g["group_key"]
            got = [c["dim_id"] for c in g["checks"]]
            need(sorted(got) == sorted(dim_ids), f"precaution/{gk}: checks 应一一覆盖 {dim_ids}，实际 {got}")
            for c in g["checks"] + g.get("extra_checks", []):
                label = c.get("dim_id") or c.get("name") or "?"
                if c["status"] != "PRESENT":
                    need(
                        c.get("material_id") is None and c.get("quote") is None,
                        f"precaution/{gk}/{label}: 非 PRESENT 不应带 material_id/quote",
                    )
                    continue
                mid = c["material_id"]
                need(mid in views, f"precaution/{gk}/{label}: 材料 {mid} 没有 View")
                if mid in views:
                    need(in_view(views[mid], c["quote"]), f"precaution/{gk}/{label}: quote 核不上 {c['quote']!r}")
                need(box_ok(c.get("box")), f"precaution/{gk}/{label}: box 非法 {c.get('box')}")
                req = c.get("requirement")
                if req and req["verdict"] in ("MEETS", "BELOW"):
                    need(req.get("actual_num") is not None, f"precaution/{gk}/{label}: verdict={req['verdict']} 但缺 actual_num")

    # ---- finding（D 内部） ----
    for fd in findings:
        validate(fd, "finding.schema.json", fd["finding_id"])
        for j, ref in enumerate(fd["refs"]):
            if ref["kind"] != "material":
                continue
            mid = ref["material_id"]
            need(mid in views, f"{fd['finding_id']}/refs[{j}]: 材料 {mid} 没有 View")
            if mid in views:
                need(in_view(views[mid], ref["quote"]), f"{fd['finding_id']}/refs[{j}]: quote 核不上 {ref['quote']!r}")

    cp_status = {cp["point_id"]: cp["status"] for cp in cps}
    pending_by_session: dict[str, int] = {}
    for cp in cps:
        if cp["status"] == "PENDING":
            pending_by_session[cp["session_id"]] = pending_by_session.get(cp["session_id"], 0) + 1

    # ---- 摘要 ----
    for summary in summaries:
        validate(summary, "session_summary.schema.json", summary["session_id"])
        pending = pending_by_session.get(summary["session_id"], 0)
        need(
            summary["unconfirmed_count"] == pending,
            f"{summary['session_id']}: unconfirmed_count={summary['unconfirmed_count']} 与 PENDING 数 {pending} 不一致",
        )
        if summary["has_more"]:
            need(
                summary["unconfirmed_count"] > len(summary["items"]),
                f"{summary['session_id']}: has_more=true 但 items 没被折叠",
            )
        else:
            need(
                summary["unconfirmed_count"] == len(summary["items"]),
                f"{summary['session_id']}: has_more=false 时 items 应等于总数",
            )
        for item in summary["items"]:
            need(item["point_id"] in cp_ids, f"{summary['session_id']}: 摘要引用了不存在的确认点 {item['point_id']}")
            need(
                cp_status.get(item["point_id"]) == "PENDING",
                f"{summary['session_id']}: 摘要里混进了非 PENDING 的 {item['point_id']}",
            )

    # ---- 措辞（违禁词） ----
    if BANNED.exists():
        banned = [ln.strip() for ln in BANNED.read_text(encoding="utf-8").splitlines() if ln.strip() and not ln.startswith("#")]
        texts = [fd["statement"] for fd in findings] + [cp["title"] for cp in cps] + [cp["suggestion"] for cp in cps]
        if prec_path.exists():
            prec = load(prec_path)
            texts += [d["why"] for d in prec["session_dimensions"]]
            for g in prec["groups"]:
                for c in g["checks"] + g.get("extra_checks", []):
                    texts += [c.get("issue") or "", c.get("name") or ""]
        for text in texts:
            for word in banned:
                need(word not in text, f"措辞命中违禁词「{word}」：{text}")

    # ---- 省赛（2026-12-22）：M1—M5 对象与 T1/T2 样例 ----
    provincial = CONTRACTS / "fixtures" / "provincial"
    t1_path = provincial / "t1-course.json"
    if t1_path.exists():
        t1 = load(t1_path)
        intent, offers, purchase = t1["intent"], t1["offers"], t1["purchase"]
        outcomes, prefs, decision = t1["outcomes"], t1["preferences"], t1["decision"]
        sid = intent["session_id"]
        validate(intent, "intent.schema.json", f"{t1_path.name}/intent")
        for o in offers:
            validate(o, "offer.schema.json", f"t1/{o['offer_id']}@{o['version']}")
            need(o["session_id"] == sid, f"t1/{o['offer_id']}: session_id 与本次需求不一致")
        need(len({(o["offer_id"], o["version"]) for o in offers}) == len(offers),
             "t1: (offer_id, version) 有重复")
        current_by_offer = {}
        for o in offers:
            current_by_offer.setdefault(o["offer_id"], []).append(o["current"])
        need(all(v.count(True) == 1 for v in current_by_offer.values()),
             "t1: 同一 offer_id 应恰有一个 current 版本")
        chosen_key = (t1["selected_offer"]["offer_id"], t1["selected_offer"]["version"])
        chosen = [o for o in offers if (o["offer_id"], o["version"]) == chosen_key]
        need(len(chosen) == 1 and chosen[0]["current"], "t1: selected_offer 必须是存在的 current 版本")
        validate(purchase, "purchase.schema.json", "t1/purchase")
        need(purchase["session_id"] == sid, "t1/purchase: session_id 不一致")
        snap = purchase["offer_snapshot"]
        need((snap["offer_id"], snap["version"]) == chosen_key,
             "t1/purchase: offer_snapshot 不是选中的报价版本")
        need(purchase["paid_minor"] == 25900, "t1/purchase: 实付应为我们合成的 25900 分")
        for o in outcomes:
            validate(o, "outcome.schema.json", f"t1/{o['outcome_id']}")
            need(o["purchase_id"] == purchase["purchase_id"], f"t1/{o['outcome_id']}: 订单不存在")
        for p in prefs:
            validate(p, "preference.schema.json", f"t1/{p['preference_id']}")
            need(p["source_purchase_id"] == purchase["purchase_id"],
                 f"t1/{p['preference_id']}: 来源 purchase 不存在")
            need(p["source_outcome_id"] in {o["outcome_id"] for o in outcomes},
                 f"t1/{p['preference_id']}: 来源 outcome 不存在")
            need(p["scope"] in (chosen[0]["delivery_kind"], "ANY") if chosen else False,
                 f"t1/{p['preference_id']}: scope 不适用于所选交付方式")
            need(p["authorized"] and p["active"] and p["revoked_at"] is None,
                 f"t1/{p['preference_id']}: 示例应为用户已授权、生效中")
        validate(decision, "decision.schema.json", "t1/decision")
        need(decision["session_id"] == sid, "t1/decision: session_id 不一致")
        need(decision["has_more"] == (len(decision["items"]) > 3),
             "t1/decision: has_more 应等于 items 超过首屏 3 条")
        pids = {p["preference_id"] for p in prefs}
        for it in decision["items"]:
            if it["kind"] == "PREFERENCE":
                need(it.get("preference_id") in pids, f"t1/decision/{it['item_id']}: 偏好不存在")
        # 样例里「跨档不继承」必须真的按组给：基础班缺少期限，进阶班是 90 天。
        by_group = {o["group_key"]: o for o in offers if o["current"]}
        need(by_group["g_0001"]["validity"] is None, "t1: 基础班不得继承 90 天期限")
        need(by_group["g_0002"]["validity"] == "回放 90 天", "t1: 进阶班应写 90 天期限")

    t2_path = provincial / "t2-unit-price.json"
    if t2_path.exists():
        t2 = load(t2_path)
        validate(t2["intent"], "intent.schema.json", "t2/intent")
        for o in t2["offers"]:
            validate(o, "offer.schema.json", f"t2/{o['offer_id']}@{o['version']}")
        for p in t2["purchases"]:
            validate(p, "purchase.schema.json", f"t2/{p['purchase_id']}")
        cur, prev = t2["offers"][0], t2["purchases"][0]
        cmp = t2["comparison"]
        validate(cmp, "price_comparison.schema.json", "t2/comparison")
        need(cmp["comparable"] is True and not cmp["reasons"], "t2: 样例同口径应可比")
        need(cmp["total_delta_minor"] == cur["payable_minor"] - prev["paid_minor"],
             "t2: 总价差应为本次应付 - 上次实付")

        def unit_price_per_kg(amount_minor: int, value: str, count: int) -> Decimal:
            # 本 fixture 两份都是 g；按「分 / 克 × 1000 / 100」换成元/千克。
            per_g = Decimal(amount_minor) / (Decimal(value) * count)
            return (per_g * 1000 / 100).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)

        cur_up = unit_price_per_kg(cur["payable_minor"], cur["quantity_value"], cur["quantity_count"])
        prev_up = unit_price_per_kg(prev["paid_minor"], prev["quantity_value"], prev["quantity_count"])
        need(Decimal(cmp["current_unit_price"]) == cur_up, f"t2: 当前单位价应算得 {cur_up}")
        need(Decimal(cmp["previous_unit_price"]) == prev_up, f"t2: 上次单位价应算得 {prev_up}")
        need(cmp["delta_unit_price"] == str(cur_up - prev_up),
             "t2: 单位价差应为两者之差")
        delta_pct = ((cur_up - prev_up) / prev_up * 100).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)
        need(cmp["delta_percent"] == f"{delta_pct}%", f"t2: 涨跌幅应算得 {delta_pct}%")
        after = t2.get("comparison_after_recipe_change")
        if after is not None:
            validate(after, "price_comparison.schema.json", "t2/comparison_after_recipe_change")
            need(after["comparable"] is False and after["reasons"],
                 "t2: 换配方后应拒算并给出原因")
            for k in ("current_unit_price", "previous_unit_price", "delta_unit_price",
                      "delta_percent", "total_delta_minor"):
                need(after[k] is None, f"t2/{after.get('offer_id')}: 拒算时 {k} 应为 null")

        # T2 增量：无会话补录旧单（manual=true）与 refund_settled
        mp = t2.get("manual_purchase")
        if mp is not None:
            validate(mp, "purchase.schema.json", "t2/manual_purchase")
            need(mp.get("manual") is True, "t2/manual_purchase: manual 应为 true")
            need(mp["session_id"] == "", "t2/manual_purchase: 无会话补录的 session_id 应为空串")
            need(mp["offer_snapshot"].get("group_key") == "MANUAL",
                 "t2/manual_purchase: 补录快照 group_key 应为 MANUAL")
            need(mp["source_available"] is False and mp["evidence"] == [],
                 "t2/manual_purchase: 补录旧单没有原文凭据，source_available 应为 false、evidence 为空")
            need(mp["comparison_key"] == cur["comparison_key"],
                 "t2/manual_purchase: 应能按 comparison_key 参与同口径比价")
        for idx, outcome in enumerate(t2.get("refund_outcomes", [])):
            validate(outcome, "outcome.schema.json", f"t2/refund_outcomes[{idx}]")
            need(outcome.get("refund_minor", 0) > 0, f"t2/refund_outcomes[{idx}]: 应展示退款金额")
            need(isinstance(outcome.get("refund_settled"), bool),
                 f"t2/refund_outcomes[{idx}]: 应显式带 refund_settled")
        ro = t2.get("refund_outcomes", [])
        if len(ro) >= 2:
            need(ro[0]["refund_settled"] is False and ro[-1]["refund_settled"] is True,
                 "t2/refund_outcomes: 应同时有未结清与已结清两态（最后一条已结清）")

    # ---- 省赛 2026-12-24 增量：T3 充值、T4 次卡、M1 购物前历史提示 ----
    t3_path = provincial / "t3-recharge.json"
    if t3_path.exists():
        t3 = load(t3_path)
        validate(t3["intent"], "intent.schema.json", "t3/intent")
        for o in t3["offers"]:
            validate(o, "offer.schema.json", f"t3/{o['offer_id']}@{o['version']}")
            need(o["delivery_kind"] == "RECHARGE", f"t3/{o['offer_id']}: delivery_kind 应为 RECHARGE")
            rec = o.get("recharge") or {}
            need(rec.get("base_credit") and rec.get("first_top_up_bonus"),
                 f"t3/{o['offer_id']}: 应分列基础到账与首充赠送")
            need("bonus_condition" in rec and rec["bonus_condition"] is None,
                 f"t3/{o['offer_id']}: 资格未写明必须为 null（待核）")
        validate(t3["decision"], "decision.schema.json", "t3/decision")
        items = t3["decision"]["items"]
        kinds = {it["kind"] for it in items}
        need("RECHARGE_CREDIT" in kinds, "t3/decision: 应单列基础到账条目")
        need("RECHARGE_BONUS_PENDING" in kinds, "t3/decision: 应单列首充赠送待核条目")
        credit = next((it for it in items if it["kind"] == "RECHARGE_CREDIT"), None)
        bonus = next((it for it in items if it["kind"] == "RECHARGE_BONUS_PENDING"), None)
        if credit and bonus:
            need("600" in credit["detail"], "t3/decision: 基础到账应写 600")
            need("60" in bonus["detail"] and "待核" in bonus["detail"] and "资格" in bonus["detail"],
                 "t3/decision: 首充赠送应写 60、资格未写明、待核")
            need(credit["detail"] != bonus["detail"], "t3/decision: 到账与赠送不得合并成一条")
        joined = "\n".join((it.get("detail") or "") + (it.get("suggestion") or "") for it in items)
        for word in ("运费", "物流", "发货", "快递", "保修", "成色", "少发"):
            need(word not in joined, f"t3/decision: 充值决策不应出现「{word}」")
        need(all(it["kind"] != "PREFERENCE" for it in items),
             "t3/decision: 充值不应触发网课/课程范围偏好")

    t4_path = provincial / "t4-pass.json"
    if t4_path.exists():
        t4 = load(t4_path)
        validate(t4["intent"], "intent.schema.json", "t4/intent")
        for o in t4["offers"]:
            validate(o, "offer.schema.json", f"t4/{o['offer_id']}@{o['version']}")
            plan = o.get("pass_plan") or {}
            need(plan.get("remaining_uses") == 8 and plan.get("remaining_weeks") == "4"
                 and plan.get("planned_per_week") == "1", "t4: 主样例的次卡输入应为 8 次 / 4 周 / 每周 1 次")
            need(plan.get("started_at") and plan.get("valid_until"), "t4: 主样例应写明显起算日与到期日")
        main = t4["decision"]
        validate(main, "decision.schema.json", "t4/decision")
        est = main.get("pass_estimate") or {}
        need(est.get("computable") is True, "t4: 全量输入应可算")
        need(est.get("weekly_required") == "2", "t4: 平均每周需用次数应为 2")
        need(est.get("planned_remaining") == "4", "t4: 按计划约余次数应为 4")
        need(est.get("planned_uses") == "4" and est.get("reasons") == [],
             "t4: 按计划用 4 次、可算时 reasons 应为空")
        need(est.get("formula") is not None, "t4: 应给可展示的计算过程")
        for offer_key, decision_key, keyword in (
            ("missing_start_offer", "missing_start_decision", "起算日"),
            ("missing_deadline_offer", "missing_deadline_decision", "到期日"),
        ):
            variant = t4.get(offer_key)
            if variant is None:
                continue
            validate(variant, "offer.schema.json", f"t4/{offer_key}")
            d = t4.get(decision_key)
            if d is None:
                continue
            validate(d, "decision.schema.json", f"t4/{decision_key}")
            e = d.get("pass_estimate") or {}
            need(e.get("computable") is False, f"t4/{decision_key}: 缺期限应拒算")
            need(bool(e.get("reasons")) and any(keyword in r for r in e["reasons"]),
                 f"t4/{decision_key}: 拒算原因应写明「{keyword}」")
            need(all(e.get(k) is None for k in ("weekly_required", "planned_uses", "planned_remaining", "formula")),
                 f"t4/{decision_key}: 拒算时不得给估算数字")

    m1_path = provincial / "m1-history-hint.json"
    if m1_path.exists():
        m1 = load(m1_path)
        validate(m1["intent"], "intent.schema.json", "m1/intent")
        for o in m1["offers"]:
            validate(o, "offer.schema.json", f"m1/{o['offer_id']}@{o['version']}")
        for p in m1["purchases"]:
            validate(p, "purchase.schema.json", f"m1/{p['purchase_id']}")
        validate(m1["decision"], "decision.schema.json", "m1/decision")
        items = m1["decision"]["items"]
        kinds = {it["kind"] for it in items}
        need({"ACTIVE_BENEFIT", "REPEAT_PURCHASE"} <= kinds,
             "m1/decision: 应同时有同类有效权益与疑似重复已购提示")
        pids = {p["purchase_id"] for p in m1["purchases"]}
        for it in items:
            if it["kind"] in ("ACTIVE_BENEFIT", "REPEAT_PURCHASE"):
                need(it.get("related_purchase_id") in pids,
                     f"m1/decision/{it['item_id']}: history hint 应指向存在的历史订单")
                need(it["priority"] == 2, f"m1/decision/{it['item_id']}: 历史提示 priority 应为 2")
        validate(m1["decision_history_off"], "decision.schema.json", "m1/decision_history_off")
        need(all(it["kind"] not in ("ACTIVE_BENEFIT", "REPEAT_PURCHASE")
                 for it in m1["decision_history_off"]["items"]),
             "m1/decision_history_off: 关闭个人历史时不得出现历史提示")

    if errors:
        print(f"FAIL: {len(errors)} 处不一致（共 {checks} 项检查）", file=sys.stderr)
        for e in errors:
            print("  - " + e, file=sys.stderr)
        return 1

    print(f"OK: 契约与 fixture 自洽（{checks} 项检查）")
    print(f"   材料 {len(bundles)} 份 / View {len(views)} 份 / 点 {sum(len(p['points']) for p in points.values())} 条 / 确认点 {len(cps)} 条")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
