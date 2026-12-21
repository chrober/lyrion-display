# F-Droid submissions

The public developer/maintainer name is **Christoph O'Bermair**.
No personal email is required in F-Droid metadata.

## Publishing policy

- **F-Droid submission** checks for eligible published releases daily at
   04:27 UTC on `main`. The schedule is inert until explicitly enabled. It
   also supports releases published before the configured start date.
- Both automatic and manual submissions require metadata lint, an independent
   reproducible build and verification of the signed GitHub APK before opening
   a GitLab fdroiddata merge request. F-Droid maintainers decide on publication.
- GitHub repository permissions are read-only. The GitLab token is scoped to
   the submit environment and is never exposed to planning or build jobs.

## One-time setup (user action)

1. Create a GitLab account with the desired public display name, optionally
   using GitLab's private commit email feature.
2. Fork [fdroid/fdroiddata](https://gitlab.com/fdroid/fdroiddata) to your
   GitLab account. The submission branch starts at the verified upstream
   commit. The fork's default branch may lag upstream, but must not diverge.
3. Add repository variable `FDROID_GITLAB_FORK_PROJECT_ID` with the
   verified numeric ID **89337343** for [chrober/fdroiddata](https://gitlab.com/chrober/fdroiddata).
   The fork is owned by the existing GitLab account `chrober`; do not
   confuse it with the upstream project ID 36528.
4. In GitHub Settings > Environments create `fdroid-automation`, restrict deployments
   to `main`, and do not require reviewers for this environment. Add environment
   secret `FDROID_GITLAB_TOKEN` with only the GitLab API access needed for the
   fork and MRs. Rotate it before it expires. For optional manual submission,
   configure a separate `fdroid-submission` environment with the token and
   required reviewers. Move any existing repository-wide token into the
   intended environments. Dry runs require neither environment nor token.

These credentials/settings are intentionally **not configured by code**.

## Automatic submissions

Set these GitHub Actions repository variables before enabling automation:

| Variable | Value |
| --- | --- |
| `FDROID_NOT_BEFORE` | Earliest submission date in UTC (`YYYY-MM-DD`). |
| `FDROID_FIRST_RELEASE_TAG` | Exact published, stable tag reviewed for first inclusion, for example `v0.6.0`. |
| `FDROID_REVIEWED_ITEMS` | Comma-separated checklist IDs actually reviewed for that tag (see below). |
| `FDROID_POLICY_EVIDENCE` | One-line explanation and public evidence URL for Inclusion Policy Quality point 6. |
| `FDROID_AUTOMATION` | Set to `true` last to enable scheduled submission; unset to pause it. |

First verify eligibility under the current [inclusion policy](https://f-droid.org/docs/Inclusion_Policy)
and review the exact tag in a dry run. The workflow never infers checklist
answers from QA. For first inclusion, the required IDs are
`1,2,3,4,5,6,7,8,9,12,13,14,15,16,17,18,19,21,23,24,25,28`.
Conditional items 10, 11, 20 and 22 may be left unchecked when not applicable;
items 26 and 27 must stay unchecked until official CI and Reports review.

Once the date has been reached, the workflow uses the configured tag for
first inclusion. When the metadata exists in official fdroiddata, it switches
to the latest published stable GitHub release if newer than the F-Droid version.
The release commit must be reachable from `main`. Planning skips when an app
MR is already open; an unexpected existing submission branch stops the run
for review rather than creating duplicate MRs. No manual dispatch or approval
is needed for eligible scheduled runs after setup.

## Manual dry run and fallback

1. Publish the signed GitHub release to check.
2. In Actions, choose **F-Droid submission** on branch `main`.
3. Run `release_tag=v0.4.0`, `mode=dry-run`. The workflow checks tag/source
   identity, Android version, source recipe, F-Droid metadata lint, independent
   F-Droid Trixie Java 25 rebuild, GitHub APK checksum/certificate and
   `apksigcopier compare --unsigned`.
4. Review the uploaded metadata, QA evidence and `mr-description.md`. The MR
   commits only `metadata/com.chrober.lmsmaterial.nowplaying.yml`; listing text
   and screenshots stay in upstream Fastlane.
5. To submit manually, rerun with `mode=submit`, `confirmation=SUBMIT <selected tag>`
   and the appropriate `submission_kind`. First inclusion requires the
   human-reviewed `reviewed_items` and `policy_evidence` inputs. Updates leave
   those inputs empty. Approve the `fdroid-submission` environment.

For v0.4.0 the generated F-Droid recipe is pinned to the exact released
commit and Java 25 toolchain. The original **disabled** v0.3.0 Java 17
draft in this repo is deliberately preserved for historical QA.
`AutoUpdateMode: None` and `UpdateCheckMode: Static` remain in force.

## Official MR template

The new-app title is exactly `New app: Lyrion Display`. The description uses
the [official Default.md template](https://gitlab.com/fdroid/fdroiddata/-/blob/master/.gitlab/merge_request_templates/Default.md)
pinned in [fdroid/Default.md](fdroid/Default.md), with an abstract, motivation,
tag-pinned screenshots and the full checklist. The submission job checks the
upstream template at the verified upstream commit before making any write;
if it changed, update the pinned copy, renderer and tests before retrying.
Dry runs use the pinned template and do not contact GitLab. The workflow uses
submission tools pinned to its own run commit even when building older
immutable release tags. No checkboxes are marked unless explicitly supplied by
the reviewer; upstream CI/report items cannot be marked by this workflow.
MR descriptions for `v0.6.0` and later disclose the optional Fontsource and
jsDelivr access. Neither service is needed during the build.

## Limitations

The first GitLab MR is subject to F-Droid's licensing, metadata, scanner,
reproducibility and buildserver review. The buildserver CI image is not
proof of official production acceptance. Actual publishing occurs only
after F-Droid maintainers merge and process the metadata.

See [F-Droid's submission guide](https://f-droid.org/en/docs/Submitting_to_F-Droid_Quick_Start_Guide/)
and [Build Metadata Reference](https://f-droid.org/en/docs/Build_Metadata_Reference/).
