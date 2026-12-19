#!/usr/bin/env python3
"""Validate bundled seed.json and curated.json artifacts (no network needed)."""

from __future__ import annotations

import argparse
import json
import math
import re
import sys
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parents[1]
FULL_NAME_RE = re.compile(r"^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
ALLOWED_RISK_FLAGS = {"archived", "stale_180d", "no_license", "star_age_anomaly", "low_fork_ratio"}
EXPECTED_CATEGORIES = [
    ("curated", "精选"),
    ("hot", "热门走红"),
    ("ai", "AI"),
    ("android", "Android"),
    ("devtools", "开发工具"),
    ("all", "全部"),
]


class Validator:
    def __init__(self) -> None:
        self.errors: list[str] = []

    def fail(self, message: str) -> None:
        self.errors.append(message)

    def require(self, condition: bool, message: str) -> None:
        if not condition:
            self.fail(message)

    def check_iso(self, value: Any, where: str) -> datetime | None:
        if not isinstance(value, str):
            self.fail(f"{where}: expected ISO-8601 string, got {type(value).__name__}")
            return None
        try:
            text = value[:-1] + "+00:00" if value.endswith("Z") else value
            parsed = datetime.fromisoformat(text)
            if parsed.tzinfo is None:
                parsed = parsed.replace(tzinfo=timezone.utc)
            return parsed.astimezone(timezone.utc)
        except ValueError:
            self.fail(f"{where}: invalid ISO-8601 timestamp: {value!r}")
            return None

    def check_str_or_none(self, value: Any, where: str) -> None:
        self.require(value is None or isinstance(value, str), f"{where}: expected string or null")

    def validate(self, seed: dict[str, Any], curated: dict[str, Any], config: dict[str, Any]) -> None:
        expected_schema = int(config.get("schemaVersion", 1))
        per_category = int(config["perCategoryCount"])
        category_ids = [item[0] for item in EXPECTED_CATEGORIES]
        composition_ids = category_ids[:-1]

        self.require(seed.get("schemaVersion") == expected_schema, "seed.schemaVersion mismatch")
        self.require(curated.get("schemaVersion") == expected_schema, "curated.schemaVersion mismatch")
        generated_at = self.check_iso(seed.get("generatedAt"), "seed.generatedAt")
        curated_generated_at = self.check_iso(curated.get("generatedAt"), "curated.generatedAt")
        self.require(
            generated_at is not None and curated_generated_at is not None and generated_at == curated_generated_at,
            "seed.generatedAt and curated.generatedAt must match",
        )

        scoring_rule = seed.get("scoringRule")
        self.require(isinstance(scoring_rule, dict), "seed.scoringRule missing")
        scoring_rule = scoring_rule if isinstance(scoring_rule, dict) else {}
        self.require(scoring_rule.get("version") == config["scoring"]["version"], "seed.scoringRule.version mismatch")
        weights = scoring_rule.get("weights")
        self.require(isinstance(weights, dict), "seed.scoringRule.weights missing")
        weights = weights if isinstance(weights, dict) else {}
        expected_weights = config["scoring"]["weights"]
        self.require(set(weights) == set(expected_weights), "seed.scoringRule.weights keys mismatch")
        for key, value in expected_weights.items():
            self.require(
                isinstance(weights.get(key), (int, float)) and abs(float(weights.get(key, 0)) - float(value)) < 1e-9,
                f"seed.scoringRule.weights.{key} mismatch",
            )
        self.require(
            abs(sum(float(v) for v in expected_weights.values()) - 1.0) < 1e-6,
            "scoring weights must sum to 1",
        )
        hot_rule = seed.get("hotRule")
        self.require(isinstance(hot_rule, dict), "seed.hotRule missing")
        hot_rule = hot_rule if isinstance(hot_rule, dict) else {}
        for key in ("pushedWithinDays", "minStars", "excludeArchived"):
            self.require(key in hot_rule, f"seed.hotRule.{key} missing")

        curated_doc = curated.get("curated")
        self.require(isinstance(curated_doc, list), "curated.curated must be a list")
        curated_doc = curated_doc if isinstance(curated_doc, list) else []
        self.require(
            len(curated_doc) == per_category,
            f"curated count must be {per_category}, got {len(curated_doc)}",
        )
        curated_zh: dict[str, str] = {}
        for index, item in enumerate(curated_doc):
            where = f"curated[{index}]"
            if not isinstance(item, dict):
                self.fail(f"{where}: expected object")
                continue
            full_name = item.get("fullName")
            self.require(
                isinstance(full_name, str) and bool(FULL_NAME_RE.match(full_name or "")),
                f"{where}.fullName invalid: {full_name!r}",
            )
            if isinstance(full_name, str):
                self.require(full_name not in curated_zh, f"{where}: duplicate curated repo {full_name}")
                curated_zh[full_name] = str(item.get("descriptionZh") or "").strip()
            zh = item.get("descriptionZh")
            self.require(isinstance(zh, str) and bool(zh.strip()), f"{where}.descriptionZh must be non-empty")
            self.require(item.get("confirmed") is True, f"{where}.confirmed must be true")

        category_config = curated.get("categoryConfig")
        self.require(isinstance(category_config, dict), "curated.categoryConfig missing")
        category_config = category_config if isinstance(category_config, dict) else {}
        self.require(category_config.get("order") == category_ids, "curated.categoryConfig.order mismatch")
        self.require(
            category_config.get("perCategoryCount") == per_category,
            "curated.categoryConfig.perCategoryCount mismatch",
        )
        configured = category_config.get("categories")
        self.require(isinstance(configured, list), "curated.categoryConfig.categories missing")
        configured = configured if isinstance(configured, list) else []
        self.require(len(configured) == len(EXPECTED_CATEGORIES), "curated category count mismatch")
        by_id: dict[str, dict[str, Any]] = {}
        for index, (cat_id, label) in enumerate(EXPECTED_CATEGORIES):
            if index >= len(configured) or not isinstance(configured[index], dict):
                self.fail(f"categoryConfig.categories[{index}] missing")
                continue
            cat = configured[index]
            by_id[cat_id] = cat
            self.require(cat.get("id") == cat_id, f"categoryConfig.categories[{index}].id mismatch")
            self.require(cat.get("label") == label, f"categoryConfig.categories[{index}].label mismatch")
            if cat_id in ("ai", "android", "devtools"):
                queries = cat.get("queries")
                self.require(
                    isinstance(queries, list) and len(queries) > 0 and all(isinstance(q, str) and q for q in queries),
                    f"categoryConfig.{cat_id}.queries must be a non-empty list of strings",
                )
            if cat_id == "all":
                self.require(
                    cat.get("sources") == composition_ids,
                    "categoryConfig.all.sources must list the five surface categories",
                )
        self.require(
            category_config.get("hotRule") == hot_rule,
            "curated.categoryConfig.hotRule must match seed.hotRule",
        )

        repos = seed.get("repos")
        self.require(isinstance(repos, list), "seed.repos must be a list")
        repos = repos if isinstance(repos, list) else []
        members = seed.get("categoryMembers")
        self.require(isinstance(members, dict), "seed.categoryMembers missing")
        members = members if isinstance(members, dict) else {}

        for cat_id in category_ids:
            entries = members.get(cat_id)
            self.require(isinstance(entries, list), f"seed.categoryMembers.{cat_id} missing")
            entries = entries if isinstance(entries, list) else []
            expected_count = per_category if cat_id != "all" else per_category * len(composition_ids)
            self.require(
                len(entries) == expected_count,
                f"seed.categoryMembers.{cat_id} count must be {expected_count}, got {len(entries)}",
            )
            self.require(len(set(entries)) == len(entries), f"seed.categoryMembers.{cat_id} has duplicates")

        surface_union: list[str] = []
        for cat_id in composition_ids:
            entries = members.get(cat_id) or []
            surface_union.extend(entries)
        self.require(
            len(surface_union) == len(set(surface_union)),
            "surface categories must not overlap (duplicate fullName across categories)",
        )
        self.require(
            members.get("all") == surface_union,
            "categoryMembers.all must be the concatenation of the five surface categories",
        )
        self.require(
            len(repos) == len(surface_union),
            f"seed.repos count {len(repos)} must equal unique category members {len(surface_union)}",
        )

        repo_by_name: dict[str, dict[str, Any]] = {}
        actual_order: list[str] = []
        hot_min_stars = hot_rule.get("minStars")
        hot_days = hot_rule.get("pushedWithinDays")
        for index, repo in enumerate(repos):
            where = f"repos[{index}]"
            if not isinstance(repo, dict):
                self.fail(f"{where}: expected object")
                continue
            full_name = repo.get("fullName")
            self.require(
                isinstance(full_name, str) and bool(FULL_NAME_RE.match(full_name or "")),
                f"{where}.fullName invalid: {full_name!r}",
            )
            full_name_str = str(full_name)
            if full_name_str:
                actual_order.append(full_name_str)
                self.require(full_name_str not in repo_by_name, f"duplicate repo in seed.repos: {full_name_str}")
                repo_by_name[full_name_str] = repo
            self.require(isinstance(repo.get("name"), str) and bool(repo.get("name")), f"{where}.name invalid")
            self.require(isinstance(repo.get("owner"), str) and bool(repo.get("owner")), f"{where}.owner invalid")
            self.check_str_or_none(repo.get("description"), f"{where}.description")
            self.check_str_or_none(repo.get("descriptionZh"), f"{where}.descriptionZh")
            self.require(isinstance(repo.get("stars"), int) and repo["stars"] >= 0, f"{where}.stars invalid")
            self.require(isinstance(repo.get("forks"), int) and repo["forks"] >= 0, f"{where}.forks invalid")
            self.check_str_or_none(repo.get("language"), f"{where}.language")
            topics = repo.get("topics")
            self.require(
                isinstance(topics, list) and all(isinstance(t, str) for t in topics),
                f"{where}.topics must be a list of strings",
            )
            self.check_str_or_none(repo.get("license"), f"{where}.license")
            self.check_str_or_none(repo.get("licenseName"), f"{where}.licenseName")
            pushed = self.check_iso(repo.get("pushedAt"), f"{where}.pushedAt")
            self.check_iso(repo.get("createdAt"), f"{where}.createdAt")
            html_url = repo.get("htmlUrl")
            self.require(
                isinstance(html_url, str) and html_url.startswith("https://github.com/"),
                f"{where}.htmlUrl invalid",
            )
            self.require(isinstance(repo.get("archived"), bool), f"{where}.archived must be bool")
            category = repo.get("category")
            self.require(category in composition_ids, f"{where}.category invalid: {category!r}")
            self.require(
                full_name_str in (members.get(str(category)) or []),
                f"{where} ({full_name_str}) category {category!r} does not contain it in categoryMembers",
            )
            forbidden_keys = {"readme", "readmeBody", "readmeContent", "readmeText"}
            self.require(
                not (forbidden_keys & set(repo.keys())),
                f"{where}: seed must not embed README body (found {sorted(forbidden_keys & set(repo.keys()))})",
            )

            release = repo.get("release")
            self.require(isinstance(release, dict), f"{where}.release missing")
            release = release if isinstance(release, dict) else {}
            self.require(isinstance(release.get("hasRelease"), bool), f"{where}.release.hasRelease must be bool")
            for key in ("assetCount", "androidAssetCount", "otherAssetCount"):
                self.require(
                    isinstance(release.get(key), int) and release[key] >= 0,
                    f"{where}.release.{key} must be a non-negative int",
                )
            assets = release.get("androidAssets")
            self.require(isinstance(assets, list), f"{where}.release.androidAssets must be a list")
            assets = assets if isinstance(assets, list) else []
            for asset_index, asset in enumerate(assets):
                asset_where = f"{where}.release.androidAssets[{asset_index}]"
                if not isinstance(asset, dict):
                    self.fail(f"{asset_where}: expected object")
                    continue
                asset_name = asset.get("name")
                self.require(
                    isinstance(asset_name, str) and asset_name.lower().endswith(".apk"),
                    f"{asset_where}.name must end with .apk",
                )
                self.require(
                    isinstance(asset.get("size"), int) and asset["size"] >= 0,
                    f"{asset_where}.size invalid",
                )
                self.require(
                    isinstance(asset.get("downloadUrl"), str) and bool(asset["downloadUrl"]),
                    f"{asset_where}.downloadUrl invalid",
                )
            if release.get("hasRelease") is True:
                self.require(
                    isinstance(release.get("tagName"), str) and bool(release.get("tagName")),
                    f"{where}.release.tagName missing for release",
                )
                self.check_iso(release.get("publishedAt"), f"{where}.release.publishedAt")
                self.require(
                    release.get("assetCount") == release.get("androidAssetCount", 0) + release.get("otherAssetCount", 0),
                    f"{where}.release asset counts do not add up",
                )
                self.require(
                    len(assets) == min(5, int(release.get("androidAssetCount", 0))),
                    f"{where}.release.androidAssets should hold up to 5 entries matching androidAssetCount",
                )
            else:
                self.require(
                    release.get("tagName") is None
                    and release.get("publishedAt") is None
                    and release.get("assetCount") == 0
                    and release.get("otherAssetCount") == 0,
                    f"{where}.release fields must be empty when hasRelease is false",
                )
                self.require(len(assets) == 0, f"{where}.release.androidAssets must be empty without release")

            readme = repo.get("readmeSignals")
            self.require(isinstance(readme, dict), f"{where}.readmeSignals missing")
            readme = readme if isinstance(readme, dict) else {}
            self.require(isinstance(readme.get("hasReadme"), bool), f"{where}.readmeSignals.hasReadme must be bool")
            self.require(
                isinstance(readme.get("lengthChars"), int) and readme["lengthChars"] >= 0,
                f"{where}.readmeSignals.lengthChars invalid",
            )
            self.require(
                isinstance(readme.get("headings"), int) and readme["headings"] >= 0,
                f"{where}.readmeSignals.headings invalid",
            )
            self.require(
                isinstance(readme.get("hasCodeOrLink"), bool),
                f"{where}.readmeSignals.hasCodeOrLink must be bool",
            )
            if readme.get("hasReadme") is False:
                self.require(
                    readme.get("lengthChars") == 0
                    and readme.get("headings") == 0
                    and readme.get("hasCodeOrLink") is False,
                    f"{where}.readmeSignals must be zeroed when hasReadme is false",
                )

            score = repo.get("score")
            self.require(isinstance(score, dict), f"{where}.score missing")
            score = score if isinstance(score, dict) else {}
            self.require(score.get("version") == scoring_rule.get("version"), f"{where}.score.version mismatch")
            components = score.get("components")
            self.require(isinstance(components, dict), f"{where}.score.components missing")
            components = components if isinstance(components, dict) else {}
            self.require(
                set(components) == set(expected_weights),
                f"{where}.score.components keys mismatch",
            )
            weighted = 0.0
            for key in expected_weights:
                value = components.get(key)
                valid = isinstance(value, (int, float)) and math.isfinite(float(value)) and 0.0 <= float(value) <= 1.0
                self.require(valid, f"{where}.score.components.{key} must be in [0,1]")
                if valid:
                    weighted += float(expected_weights[key]) * float(value)
            total = score.get("total")
            self.require(isinstance(total, (int, float)) and 0.0 <= float(total) <= 1.0, f"{where}.score.total invalid")
            if isinstance(total, (int, float)):
                self.require(
                    abs(float(total) - round(weighted, 4)) < 0.0015,
                    f"{where}.score.total {total} does not match weighted components {weighted:.4f}",
                )

            risk_flags = repo.get("riskFlags")
            self.require(isinstance(risk_flags, list), f"{where}.riskFlags must be a list")
            if isinstance(risk_flags, list):
                self.require(
                    len(set(risk_flags)) == len(risk_flags),
                    f"{where}.riskFlags has duplicates",
                )
                self.require(
                    set(risk_flags) <= ALLOWED_RISK_FLAGS,
                    f"{where}.riskFlags has unknown flags: {sorted(set(risk_flags) - ALLOWED_RISK_FLAGS)}",
                )

            if category == "curated":
                expected_zh = curated_zh.get(full_name_str)
                self.require(
                    expected_zh is not None and repo.get("descriptionZh") == expected_zh,
                    f"{where} ({full_name_str}): curated descriptionZh must match curated.json",
                )
            else:
                self.require(
                    repo.get("descriptionZh") is None,
                    f"{where} ({full_name_str}): non-curated repo must not have descriptionZh",
                )

            if category == "hot" and pushed is not None and generated_at is not None:
                self.require(bool(repo.get("archived")) is False, f"{where}: hot repo must not be archived")
                self.require(
                    isinstance(hot_min_stars, int) and repo.get("stars", 0) >= hot_min_stars,
                    f"{where}: hot repo stars below hotRule.minStars",
                )
                if isinstance(hot_days, int):
                    age_days = (generated_at - pushed).total_seconds() / 86400.0
                    self.require(
                        age_days <= hot_days,
                        f"{where}: hot repo pushed {age_days:.1f} days ago exceeds hotRule.pushedWithinDays",
                    )

        self.require(
            actual_order == members.get("all"),
            "seed.repos order must match categoryMembers.all",
        )
        for cat_id in composition_ids:
            for full_name in members.get(cat_id) or []:
                self.require(full_name in repo_by_name, f"categoryMembers.{cat_id} references unknown repo {full_name}")
        for full_name in members.get("all") or []:
            self.require(full_name in repo_by_name, f"categoryMembers.all references unknown repo {full_name}")

        # coverage: every repo is in exactly one surface category and none is missing from curated
        member_of = {name: cat for cat in composition_ids for name in (members.get(cat) or [])}
        for name in repo_by_name:
            self.require(name in member_of, f"repo {name} is not assigned to any surface category")
        for name in curated_zh:
            self.require(name in (members.get("curated") or []), f"curated repo {name} missing from curated category")
        self.require(
            set(members.get("curated") or []) == set(curated_zh.keys()),
            "curated category must equal curated.json entries",
        )

    def report(self) -> int:
        if self.errors:
            print(f"VALIDATION FAILED: {len(self.errors)} error(s)", file=sys.stderr)
            for error in self.errors[:80]:
                print(f"  - {error}", file=sys.stderr)
            if len(self.errors) > 80:
                print(f"  ... and {len(self.errors) - 80} more", file=sys.stderr)
            return 1
        print("VALIDATION PASSED", file=sys.stdout)
        return 0


def main() -> int:
    try:
        sys.stdout.reconfigure(encoding="utf-8")
        sys.stderr.reconfigure(encoding="utf-8")
    except AttributeError:
        pass
    parser = argparse.ArgumentParser(description="Validate seed.json and curated.json")
    parser.add_argument("--config", default="tools/seed_pipeline.json")
    parser.add_argument("--seed", default=None)
    parser.add_argument("--curated", default=None)
    args = parser.parse_args()

    config = json.loads((ROOT / args.config).read_text(encoding="utf-8"))
    seed_path = Path(args.seed) if args.seed else ROOT / config["outputs"]["seed"]
    curated_path = Path(args.curated) if args.curated else ROOT / config["outputs"]["curated"]
    seed = json.loads(seed_path.read_text(encoding="utf-8"))
    curated = json.loads(curated_path.read_text(encoding="utf-8"))

    validator = Validator()
    validator.validate(seed, curated, config)
    if validator.errors:
        return validator.report()

    per_category = int(config["perCategoryCount"])
    labels = config["categories"]
    counts = {cat_id: len(seed["categoryMembers"][cat_id]) for cat_id in seed["categoryMembers"]}
    curated_count = sum(1 for repo in seed["repos"] if repo.get("descriptionZh"))
    with_release = sum(1 for repo in seed["repos"] if repo["release"]["hasRelease"])
    with_android_asset = sum(1 for repo in seed["repos"] if repo["release"]["androidAssetCount"] > 0)
    print(
        f"repos={len(seed['repos'])} expected={per_category * 5} "
        f"curated_zh={curated_count} releases={with_release} android_assets={with_android_asset}"
    )
    print("category counts: " + ", ".join(f"{cat_id}={counts.get(cat_id, 0)}" for cat_id in labels))
    print(f"seed={seed_path} curated={curated_path}")
    return validator.report()


if __name__ == "__main__":
    raise SystemExit(main())
