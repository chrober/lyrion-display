#!/usr/bin/env python3
"""Select an eligible F-Droid submission using read-only release and metadata APIs."""
from datetime import date, datetime, timezone
import json
import os
import re
from urllib import error, parse, request

from fdroid_mr_template import validate_review
from fdroid_prepare_submission import REPO_URL
from fdroid_submit_gitlab import FILE, UPSTREAM, YAML_READER, api_call, read_upstream_file, submission_branch

TAG_PATTERN = r"v[0-9]+\.[0-9]+\.[0-9]+"


def github_release(tag: str | None) -> dict | None:
    release = "latest" if tag is None else "tags/" + parse.quote(tag, safe="")
    headers = {"Accept": "application/vnd.github+json", "User-Agent": "lyrion-display-fdroid"}
    if os.environ.get("GH_TOKEN"):
        headers["Authorization"] = "Bearer " + os.environ["GH_TOKEN"]
    req = request.Request("https://api.github.com/repos/chrober/lyrion-display/releases/" + release,
                          headers=headers)
    try:
        with request.urlopen(req, timeout=30) as response:
            return json.load(response)
    except error.HTTPError as exc:
        if exc.code == 404:
            return None
        raise RuntimeError(f"GitHub release lookup returned HTTP {exc.code}") from None


def choose_submission(today: date, first_tag: str, not_before: str, fork_id: int,
                      reviewed_items: str, policy_evidence: str) -> tuple[str, str] | None:
    if today < date.fromisoformat(not_before):
        return None
    if fork_id <= 0:
        raise ValueError("Configure the numeric FDROID_GITLAB_FORK_PROJECT_ID")
    upstream = api_call("", "GET", "/projects/" + parse.quote(UPSTREAM, safe=""))
    if upstream.get("path_with_namespace") != UPSTREAM:
        raise ValueError("Cannot confirm official fdroiddata project")
    upstream_id = upstream["id"]
    previous_yaml = read_upstream_file("", upstream_id, FILE, "HEAD")
    kind = "new-app" if previous_yaml is None else "update"
    if kind == "new-app" and not re.fullmatch(TAG_PATTERN, first_tag):
        raise ValueError("Configure FDROID_FIRST_RELEASE_TAG for first inclusion")
    release = github_release(first_tag if kind == "new-app" else None)
    if not release or release.get("draft") is not False or release.get("prerelease") is not False:
        return None
    tag = release.get("tag_name")
    if not isinstance(tag, str) or not re.fullmatch(TAG_PATTERN, tag):
        return None
    if kind == "new-app":
        if tag != first_tag:
            return None
        validate_review(kind, reviewed_items, policy_evidence, submitting=True)
    else:
        previous = YAML_READER.load(previous_yaml)
        installed_tag = "v" + str(previous.get("CurrentVersion", "")) if isinstance(previous, dict) else ""
        if not re.fullmatch(TAG_PATTERN, installed_tag) or previous.get("Repo") != REPO_URL:
            raise ValueError("Cannot compare the current official F-Droid version for this repository")
        if tuple(map(int, tag[1:].split("."))) <= tuple(map(int, installed_tag[1:].split("."))):
            return None

    query = parse.urlencode({"state": "opened", "scope": "all", "search": "Lyrion Display", "in": "title", "per_page": 100})
    pending = api_call("", "GET", f"/projects/{upstream_id}/merge_requests?{query}")
    if len(pending) >= 100:
        raise ValueError("Cannot verify all matching open F-Droid merge requests")
    if any(re.fullmatch(r"New app: Lyrion Display|Update Lyrion Display to " + TAG_PATTERN,
                        merge_request.get("title", ""), re.IGNORECASE) for merge_request in pending):
        return None
    branch = submission_branch(tag)
    if api_call("", "GET", f"/projects/{fork_id}/repository/branches/{branch}", allow_missing=True) is not None:
        raise ValueError("Submission branch already exists; review the existing branch/MR first")
    return tag, kind


if __name__ == "__main__":
    selection = choose_submission(
        datetime.now(timezone.utc).date(),
        first_tag=os.environ.get("FDROID_FIRST_RELEASE_TAG", ""),
        not_before=os.environ.get("FDROID_NOT_BEFORE", ""),
        fork_id=int(os.environ.get("FDROID_GITLAB_FORK_PROJECT_ID") or "0"),
        reviewed_items=os.environ.get("FDROID_REVIEWED_ITEMS", ""),
        policy_evidence=os.environ.get("FDROID_POLICY_EVIDENCE", ""),
    )
    if selection is None:
        print("No eligible F-Droid submission.")
    else:
        tag, kind = selection
        with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as output:
            output.write(f"tag={tag}\nkind={kind}\n")