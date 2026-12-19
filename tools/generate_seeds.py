#!/usr/bin/env python3
"""Generate the bundled seed and curated JSON assets for 开源发现.

Development-time only. Uses a read-only GitHub token (GITHUB_TOKEN or the
token from an authenticated `gh` CLI) and writes:
  - app/src/main/assets/seeds/seed.json
  - app/src/main/assets/seeds/curated.json

The Android app build never needs a GitHub token.
"""

from __future__ import annotations

import argparse
import concurrent.futures
import json
import math
import os
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parents[1]
API_ROOT = "https://api.github.com"
USER_AGENT = "oss-discovery-seed-pipeline/1.0"
ISO_FORMAT = "%Y-%m-%dT%H:%M:%SZ"


class GitHubError(RuntimeError):
    pass


def parse_time(value: str | None) -> datetime | None:
    if not value:
        return None
    text = value.strip()
    if text.endswith("Z"):
        text = text[:-1] + "+00:00"
    parsed = datetime.fromisoformat(text)
    if parsed.tzinfo is None:
        parsed = parsed.replace(tzinfo=timezone.utc)
    return parsed.astimezone(timezone.utc)


def iso(dt: datetime) -> str:
    return dt.astimezone(timezone.utc).strftime(ISO_FORMAT)


class GitHubClient:
    def __init__(self, token: str, timeout: int = 60, search_sleep: float = 3.0) -> None:
        self.token = token
        self.timeout = timeout
        self.search_sleep = search_sleep
        self._local = threading.local()
        self._search_lock = threading.Lock()

    def _opener(self) -> urllib.request.OpenerDirector:
        opener = getattr(self._local, "opener", None)
        if opener is None:
            opener = urllib.request.build_opener()
            self._local.opener = opener
        return opener

    def _request(self, url: str, accept: str | None = None, ok_404: bool = False) -> bytes | None:
        headers = {
            "Accept": accept or "application/vnd.github+json",
            "Authorization": f"Bearer {self.token}",
            "X-GitHub-Api-Version": "2022-11-28",
            "User-Agent": USER_AGENT,
        }
        last_error = "unknown error"
        for attempt in range(6):
            request = urllib.request.Request(url, headers=headers, method="GET")
            try:
                with self._opener().open(request, timeout=self.timeout) as response:
                    data = response.read()
                    remaining = response.headers.get("X-RateLimit-Remaining")
                    reset = response.headers.get("X-RateLimit-Reset")
                    if remaining is not None and int(remaining) <= 2 and reset is not None:
                        wait = int(reset) - int(time.time()) + 2
                        if 0 < wait <= 900:
                            print(f"[rate-limit] sleeping {wait}s until core reset", flush=True)
                            time.sleep(wait)
                    return data
            except urllib.error.HTTPError as error:
                body = error.read().decode("utf-8", "replace")[:600]
                if error.code == 404 and ok_404:
                    return None
                if error.code in (403, 429) and attempt < 5:
                    retry_after = error.headers.get("Retry-After")
                    reset = error.headers.get("X-RateLimit-Reset")
                    if retry_after:
                        wait = float(retry_after)
                    elif reset and error.headers.get("X-RateLimit-Remaining") == "0":
                        wait = max(1.0, int(reset) - time.time() + 2)
                    else:
                        wait = 15.0 * (attempt + 1)
                    wait = min(wait, 900.0)
                    print(f"[retry] HTTP {error.code} for {url}; sleeping {wait:.0f}s", flush=True)
                    last_error = f"HTTP {error.code}: {body}"
                    time.sleep(wait)
                    continue
                raise GitHubError(f"GET {url} failed: HTTP {error.code}: {body}")
            except (urllib.error.URLError, TimeoutError, OSError) as error:
                last_error = str(error)
                if attempt < 5:
                    time.sleep(2.0 * (attempt + 1))
                    continue
                break
        raise GitHubError(f"GET {url} failed after retries: {last_error}")

    def get_json(self, path_or_url: str, ok_404: bool = False) -> Any:
        url = path_or_url if path_or_url.startswith("http") else API_ROOT + path_or_url
        data = self._request(url, ok_404=ok_404)
        if data is None:
            return None
        return json.loads(data.decode("utf-8"))

    def get_text(self, path: str) -> str | None:
        data = self._request(API_ROOT + path, accept="application/vnd.github.raw", ok_404=True)
        if data is None:
            return None
        return data.decode("utf-8", "replace")

    def search_repositories(self, query: str, per_page: int, page: int = 1) -> list[dict[str, Any]]:
        params = urllib.parse.urlencode(
            {"q": query, "sort": "stars", "order": "desc", "per_page": min(per_page, 100), "page": page}
        )
        with self._search_lock:
            data = self.get_json(f"/search/repositories?{params}")
            time.sleep(self.search_sleep)
        return list(data.get("items") or [])


def normalize_repo(item: dict[str, Any]) -> dict[str, Any]:
    owner = (item.get("owner") or {}).get("login")
    full_name = item.get("full_name") or ""
    if not owner and "/" in full_name:
        owner = full_name.split("/", 1)[0]
    license_info = item.get("license") if isinstance(item.get("license"), dict) else {}
    spdx = license_info.get("spdx_id")
    if spdx in (None, "", "NOASSERTION"):
        spdx = None
    license_name = license_info.get("name")
    if license_name == "Other":
        license_name = None
    return {
        "fullName": full_name,
        "name": item.get("name") or full_name.split("/")[-1],
        "owner": owner or "",
        "description": item.get("description"),
        "stars": int(item.get("stargazers_count") or 0),
        "forks": int(item.get("forks_count") or 0),
        "language": item.get("language"),
        "topics": list(item.get("topics") or []),
        "license": spdx,
        "licenseName": license_name if not spdx else None,
        "pushedAt": item.get("pushed_at"),
        "createdAt": item.get("created_at"),
        "htmlUrl": item.get("html_url") or f"https://github.com/{full_name}",
        "archived": bool(item.get("archived")),
        "fork": bool(item.get("fork")),
    }


def readme_signals(text: str | None) -> dict[str, Any]:
    if text is None:
        return {"hasReadme": False, "lengthChars": 0, "headings": 0, "hasCodeOrLink": False}
    headings = sum(1 for line in text.splitlines() if line.lstrip().startswith("#"))
    has_code_or_link = (
        "```" in text
        or "http://" in text
        or "https://" in text
        or "](" in text
    )
    return {
        "hasReadme": True,
        "lengthChars": len(text),
        "headings": headings,
        "hasCodeOrLink": has_code_or_link,
    }


def component_scores(meta: dict[str, Any], generated_at: datetime, readme: dict[str, Any], scoring: dict[str, Any]) -> dict[str, float]:
    norm = scoring["normalization"]
    stars = max(0, int(meta.get("stars") or 0))
    saturation = float(norm["stars"]["saturationStars"])
    stars_score = min(1.0, math.log10(1 + stars) / math.log10(1 + saturation))
    pushed = parse_time(meta.get("pushedAt")) or generated_at
    days = max(0.0, (generated_at - pushed).total_seconds() / 86400.0)
    half_life = float(norm["freshness"]["halfLifeDays"])
    freshness = 0.5 ** (days / half_life)

    r = norm["readme"]
    if readme.get("hasReadme"):
        readme_score = float(r["exists"])
        readme_score += float(r["lengthWeight"]) * min(1.0, readme.get("lengthChars", 0) / float(r["lengthMinChars"]))
        readme_score += float(r["headingsWeight"]) * min(1.0, readme.get("headings", 0) / float(r["headingsMin"]))
        if readme.get("hasCodeOrLink"):
            readme_score += float(r["codeOrLinkWeight"])
        readme_score = min(1.0, readme_score)
    else:
        readme_score = 0.0

    l = norm["license"]
    if meta.get("license"):
        license_score = float(l["spdx"])
    elif meta.get("licenseName"):
        license_score = float(l["licenseWithoutSpdx"])
    else:
        license_score = float(l["none"])

    m = norm["metadata"]
    has_desc = bool((meta.get("description") or "").strip())
    metadata_score = float(m["descriptionWeight"]) * (1.0 if has_desc else 0.0)
    metadata_score += float(m["topicsWeight"]) * min(1.0, len(meta.get("topics") or []) / float(m["topicsMinCount"]))

    return {
        "stars": round(stars_score, 4),
        "freshness": round(freshness, 4),
        "readme": round(readme_score, 4),
        "license": round(license_score, 4),
        "metadata": round(metadata_score, 4),
    }


def score_total(components: dict[str, float], scoring: dict[str, Any]) -> float:
    weights = scoring["weights"]
    total = sum(float(weights[key]) * float(components[key]) for key in weights)
    return round(total, 4)


def compute_risk_flags(meta: dict[str, Any], generated_at: datetime, risk_rule: dict[str, Any]) -> list[str]:
    flags: list[str] = []
    pushed = parse_time(meta.get("pushedAt"))
    created = parse_time(meta.get("createdAt"))
    stars = int(meta.get("stars") or 0)
    forks = int(meta.get("forks") or 0)
    if meta.get("archived"):
        flags.append("archived")
    if pushed is None or (generated_at - pushed).total_seconds() / 86400.0 > float(risk_rule["staleDays"]):
        flags.append("stale_180d")
    if not meta.get("license") and not meta.get("licenseName"):
        flags.append("no_license")
    anomaly = risk_rule["starAgeAnomaly"]
    if created is not None and stars >= int(anomaly["minStars"]):
        age_days = (generated_at - created).total_seconds() / 86400.0
        if age_days <= float(anomaly["maxAgeDays"]):
            flags.append("star_age_anomaly")
    low_fork = risk_rule["lowForkRatio"]
    if stars >= int(low_fork["minStars"]) and (forks / max(stars, 1)) < float(low_fork["maxForkStarRatio"]):
        flags.append("low_fork_ratio")
    return flags


def summarize_release(release: dict[str, Any] | None) -> dict[str, Any]:
    if not release:
        return {
            "hasRelease": False,
            "tagName": None,
            "publishedAt": None,
            "assetCount": 0,
            "androidAssetCount": 0,
            "androidAssets": [],
            "otherAssetCount": 0,
        }
    assets = list(release.get("assets") or [])
    android_assets = []
    other_count = 0
    for asset in assets:
        name = str(asset.get("name") or "")
        if name.lower().endswith(".apk"):
            android_assets.append(
                {
                    "name": name,
                    "size": int(asset.get("size") or 0),
                    "downloadUrl": asset.get("browser_download_url"),
                }
            )
        else:
            other_count += 1
    return {
        "hasRelease": True,
        "tagName": release.get("tag_name"),
        "publishedAt": release.get("published_at"),
        "assetCount": len(assets),
        "androidAssetCount": len(android_assets),
        "androidAssets": android_assets[:5],
        "otherAssetCount": other_count,
    }


def search_category_candidates(
    client: GitHubClient, queries: list[str], per_page: int, label: str, seen: dict[str, dict[str, Any]]
) -> list[dict[str, Any]]:
    for query in queries:
        items = client.search_repositories(query, per_page)
        new_count = 0
        for item in items:
            meta = normalize_repo(item)
            if meta["fork"] or meta["archived"] or not meta["fullName"]:
                continue
            if meta["fullName"] in seen:
                continue
            seen[meta["fullName"]] = meta
            new_count += 1
        print(f"[search] {label}: query='{query}' returned={len(items)} new={new_count}", flush=True)
    return list(seen.values())


def hot_candidates(
    client: GitHubClient,
    hot_rule: dict[str, Any],
    generated_at: datetime,
    per_page: int,
    target_count: int,
) -> list[dict[str, Any]]:
    cutoff = (generated_at - timedelta(days=int(hot_rule["pushedWithinDays"]))).date().isoformat()
    query = f"stars:>={int(hot_rule['minStars'])} pushed:>={cutoff}"
    print(f"[search] hot: query='{query}'", flush=True)
    results: list[dict[str, Any]] = []
    seen: set[str] = set()
    for page in range(1, 6):
        items = client.search_repositories(query, per_page, page=page)
        if not items:
            break
        for item in items:
            meta = normalize_repo(item)
            if meta["fork"] or meta["archived"] or not meta["fullName"]:
                continue
            if meta["fullName"] in seen:
                continue
            if meta["stars"] < int(hot_rule["minStars"]):
                continue
            pushed = parse_time(meta.get("pushedAt"))
            if pushed is None:
                continue
            if (generated_at - pushed) > timedelta(days=int(hot_rule["pushedWithinDays"])):
                continue
            seen.add(meta["fullName"])
            results.append(meta)
        print(f"[search] hot: page={page} eligible={len(results)} cutoff={cutoff}", flush=True)
        if len(results) >= target_count * 2 or len(items) < per_page:
            break
    return results


def partial_score(meta: dict[str, Any], generated_at: datetime, scoring: dict[str, Any]) -> float:
    components = component_scores(meta, generated_at, readme_signals(None), scoring)
    return score_total(components, scoring)


def pick_candidates(
    candidates: list[dict[str, Any]],
    count: int,
    selected: set[str],
    generated_at: datetime,
    scoring: dict[str, Any],
    label: str,
    exclude_archived: bool,
) -> list[str]:
    eligible: list[tuple[float, int, str]] = []
    for meta in candidates:
        full_name = meta["fullName"]
        if full_name in selected:
            continue
        if exclude_archived and meta["archived"]:
            continue
        score = partial_score(meta, generated_at, scoring)
        eligible.append((score, meta["stars"], full_name))
    eligible.sort(key=lambda item: (-item[0], -item[1], item[2]))
    chosen = [name for _, _, name in eligible[:count]]
    if len(chosen) < count:
        raise SystemExit(
            f"Not enough candidates for {label}: need {count}, found {len(chosen)} after exclusions. "
            "Lower the star thresholds or add more queries in tools/seed_pipeline.json."
        )
    return chosen


def fetch_repo_detail(
    client: GitHubClient, full_name: str, generated_at: datetime, config: dict[str, Any], curated_zh: dict[str, str], category: str
) -> dict[str, Any]:
    repo = client.get_json(f"/repos/{full_name}")
    if repo is None:
        raise GitHubError(f"Repository not found: {full_name}")
    meta = normalize_repo(repo)
    readme_text = client.get_text(f"/repos/{full_name}/readme")
    readme = readme_signals(readme_text)
    release_raw = client.get_json(f"/repos/{full_name}/releases/latest", ok_404=True)
    release = summarize_release(release_raw)
    components = component_scores(meta, generated_at, readme, config["scoring"])
    total = score_total(components, config["scoring"])
    return {
        "fullName": meta["fullName"],
        "name": meta["name"],
        "owner": meta["owner"],
        "description": meta["description"],
        "descriptionZh": curated_zh.get(full_name),
        "stars": meta["stars"],
        "forks": meta["forks"],
        "language": meta["language"],
        "topics": meta["topics"],
        "license": meta["license"],
        "licenseName": meta["licenseName"],
        "pushedAt": meta["pushedAt"],
        "createdAt": meta["createdAt"],
        "htmlUrl": meta["htmlUrl"],
        "archived": meta["archived"],
        "category": category,
        "release": release,
        "readmeSignals": readme,
        "score": {
            "total": total,
            "version": config["scoring"]["version"],
            "components": components,
        },
        "riskFlags": compute_risk_flags(meta, generated_at, config["riskRule"]),
    }


def resolve_token(explicit: str | None) -> str:
    if explicit:
        return explicit.strip()
    env_token = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN")
    if env_token and env_token.strip():
        return env_token.strip()
    try:
        result = subprocess.run(
            ["gh", "auth", "token"], capture_output=True, text=True, timeout=20, check=False
        )
        if result.returncode == 0 and result.stdout.strip():
            return result.stdout.strip()
    except (OSError, subprocess.SubprocessError):
        pass
    raise SystemExit(
        "GitHub token required. Export GITHUB_TOKEN (read-only PAT), or login with `gh auth login` and retry.\n"
        "Tip: required scopes are read-only access to public repositories (a fine-grained PAT with public read is enough)."
    )


def main() -> int:
    parser = argparse.ArgumentParser(description="Generate 开源发现 seed.json and curated.json")
    parser.add_argument("--config", default="tools/seed_pipeline.json")
    parser.add_argument("--token", default=None)
    parser.add_argument("--workers", type=int, default=6)
    parser.add_argument("--generated-at", default=None, help="Override generatedAt (ISO-8601), mainly for testing")
    args = parser.parse_args()

    try:
        sys.stdout.reconfigure(encoding="utf-8")
    except AttributeError:
        pass

    config_path = ROOT / args.config
    config = json.loads(config_path.read_text(encoding="utf-8"))
    curated_source = ROOT / config["outputs"]["curatedSource"]
    curated_items = json.loads(curated_source.read_text(encoding="utf-8"))
    generated_at = parse_time(args.generated_at) if args.generated_at else datetime.now(timezone.utc)
    assert generated_at is not None
    generated_iso = iso(generated_at)

    if len(curated_items) != int(config["perCategoryCount"]):
        # curated count is intentionally allowed to be close to perCategoryCount, but schema check expects exact.
        print(
            f"[warn] curated list has {len(curated_items)} items, expected {config['perCategoryCount']}",
            flush=True,
        )
    curated_source_items: list[tuple[str, str]] = []
    seen_input: set[str] = set()
    for item in curated_items:
        full_name = str(item.get("fullName", "")).strip()
        zh = str(item.get("descriptionZh", "")).strip()
        if not full_name or "/" not in full_name:
            raise SystemExit(f"Invalid curated fullName: {item}")
        if not zh:
            raise SystemExit(f"Curated item missing descriptionZh: {item}")
        if not item.get("confirmed"):
            raise SystemExit(f"Curated item not confirmed: {item}")
        if full_name.lower() in seen_input:
            raise SystemExit(f"Duplicate curated repo: {full_name}")
        seen_input.add(full_name.lower())
        curated_source_items.append((full_name, zh))

    token = resolve_token(args.token)
    client = GitHubClient(
        token,
        search_sleep=float(config["search"].get("sleepSecondsBetweenRequests", 3.0)),
    )

    # Resolve curated names to GitHub's canonical full_name (case can differ, e.g. VideoLAN/vlc).
    def resolve_curated(pair: tuple[str, str]) -> tuple[str, str, str]:
        full_name, zh = pair
        repo = client.get_json(f"/repos/{full_name}")
        if repo is None:
            raise GitHubError(f"Curated repository not found: {full_name}")
        canonical = normalize_repo(repo)["fullName"]
        return full_name, canonical, zh

    curated_names: list[str] = []
    curated_zh: dict[str, str] = {}
    with concurrent.futures.ThreadPoolExecutor(max_workers=max(1, args.workers)) as pool:
        resolved = list(pool.map(resolve_curated, curated_source_items))
    for input_name, canonical, zh in resolved:
        if canonical in curated_zh:
            raise SystemExit(f"Curated repos resolve to the same repository: {canonical}")
        curated_names.append(canonical)
        curated_zh[canonical] = zh
        if canonical != input_name:
            print(f"[curated] canonicalized {input_name} -> {canonical}", flush=True)

    per_page = int(config["search"].get("perPage", 100))
    per_category = int(config["perCategoryCount"])
    scoring = config["scoring"]
    categories: dict[str, dict[str, Any]] = config["categories"]
    hot_rule = config["hotRule"]

    selected: dict[str, str] = {}
    members: dict[str, list[str]] = {}
    candidates_by_cat: dict[str, list[dict[str, Any]]] = {}

    # 1. Curated (manual, fixed order)
    if len(curated_names) != per_category:
        raise SystemExit(f"curated list must contain exactly {per_category} repos, got {len(curated_names)}")
    members["curated"] = curated_names
    for name in curated_names:
        selected[name] = "curated"

    # 2. Hot (rule approximation)
    hot = hot_candidates(client, hot_rule, generated_at, per_page, per_category)
    hot_names = pick_candidates(hot, per_category, set(selected), generated_at, scoring, "hot", exclude_archived=True)
    members["hot"] = hot_names
    for name in hot_names:
        selected[name] = "hot"

    # 3. Search categories
    for cat_id in ("ai", "android", "devtools"):
        cat = categories[cat_id]
        seen: dict[str, dict[str, Any]] = {}
        candidates = search_category_candidates(client, list(cat["queries"]), per_page, cat_id, seen)
        candidates_by_cat[cat_id] = candidates
        names = pick_candidates(candidates, per_category, set(selected), generated_at, scoring, cat_id, exclude_archived=True)
        members[cat_id] = names
        for name in names:
            selected[name] = cat_id

    # 4. Fetch details concurrently for all selected repos
    all_names: list[str] = []
    for cat_id in ("curated", "hot", "ai", "android", "devtools"):
        all_names.extend(members[cat_id])
    print(f"[details] fetching details for {len(all_names)} repositories with {args.workers} workers", flush=True)

    details: dict[str, dict[str, Any]] = {}
    failures: list[str] = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=max(1, args.workers)) as pool:
        future_to_name = {
            pool.submit(fetch_repo_detail, client, name, generated_at, config, curated_zh, selected[name]): name
            for name in all_names
        }
        completed = 0
        for future in concurrent.futures.as_completed(future_to_name):
            name = future_to_name[future]
            completed += 1
            try:
                details[name] = future.result()
                print(f"[details] {completed}/{len(all_names)} {name}", flush=True)
            except Exception as error:  # noqa: BLE001
                failures.append(f"{name}: {error}")
                print(f"[details] FAILED {name}: {error}", flush=True)

    if failures:
        raise SystemExit("Failed to fetch some repositories:\n" + "\n".join(failures))

    # 5. Re-sort non-curated categories by final score (stable tie-break), then build repos list.
    final_members: dict[str, list[str]] = {"curated": curated_names}
    for cat_id in ("hot", "ai", "android", "devtools"):
        names = members[cat_id]
        names.sort(
            key=lambda name: (
                -float(details[name]["score"]["total"]),
                -int(details[name]["stars"]),
                details[name]["fullName"],
            )
        )
        final_members[cat_id] = names
    final_members["all"] = []
    for cat_id in ("curated", "hot", "ai", "android", "devtools"):
        final_members["all"].extend(final_members[cat_id])

    repos: list[dict[str, Any]] = []
    for name in final_members["all"]:
        repos.append(details[name])

    seed_doc = {
        "schemaVersion": int(config["schemaVersion"]),
        "generatedAt": generated_iso,
        "scoringRule": {
            "version": scoring["version"],
            "formula": scoring["formula"],
            "weights": scoring["weights"],
        },
        "hotRule": hot_rule,
        "riskRule": config["riskRule"],
        "repos": repos,
        "categoryMembers": final_members,
    }

    curated_doc = {
        "schemaVersion": int(config["schemaVersion"]),
        "generatedAt": generated_iso,
        "curated": [
            {
                "fullName": name,
                "descriptionZh": curated_zh[name],
                "confirmed": True,
            }
            for name in curated_names
        ],
        "categoryConfig": {
            "order": ["curated", "hot", "ai", "android", "devtools", "all"],
            "perCategoryCount": per_category,
            "categories": [
                {
                    "id": cat_id,
                    "label": categories[cat_id]["label"],
                    "kind": categories[cat_id]["kind"],
                    "description": categories[cat_id].get("description", ""),
                    **({"queries": categories[cat_id]["queries"]} if "queries" in categories[cat_id] else {}),
                    **({"sources": categories[cat_id]["sources"]} if "sources" in categories[cat_id] else {}),
                }
                for cat_id in ("curated", "hot", "ai", "android", "devtools", "all")
            ],
            "hotRule": hot_rule,
        },
    }

    seed_path = ROOT / config["outputs"]["seed"]
    curated_out_path = ROOT / config["outputs"]["curated"]
    seed_path.parent.mkdir(parents=True, exist_ok=True)
    curated_out_path.parent.mkdir(parents=True, exist_ok=True)
    seed_path.write_text(json.dumps(seed_doc, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    curated_out_path.write_text(json.dumps(curated_doc, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"[done] wrote {seed_path.relative_to(ROOT)} ({len(repos)} repos) and {curated_out_path.relative_to(ROOT)}", flush=True)
    for cat_id in ("curated", "hot", "ai", "android", "devtools", "all"):
        print(f"[done] {cat_id}: {len(final_members[cat_id])}", flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
