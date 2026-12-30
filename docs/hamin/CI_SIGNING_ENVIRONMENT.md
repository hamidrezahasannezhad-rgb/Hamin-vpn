# HAMIN CI — release signing secrets and a protected Environment (proposal)

Status: **proposal only, nothing configured on GitHub.** The workflow change in 2.5.1 (below, "Done in the
workflow") works without it; this document is what the owner can set up later in repository settings.

## Done in the workflow (`.github/workflows/hamin-build.yml`, 2.5.1)
- `signing` input now defaults to **`test`**; release signing only when `release` is chosen explicitly.
- The four release secrets (`HAMIN_KEYSTORE_B64`, `HAMIN_KEYSTORE_PASSWORD`, `HAMIN_KEY_ALIAS`, `HAMIN_KEY_PASSWORD`)
  are referenced by exactly two steps, both with `if: inputs.signing == 'release'`:
  1. "Signing key, release mode" (decodes the keystore, checks the certificate fingerprint);
  2. "Build APKs, release key" (the signed `assembleRelease`).
  Unit tests, licence report, the test-key build and every other step reference no secret, so a test-signed run
  never receives them (GitHub only injects a secret into a step that references it).
- Workflow-level `permissions: contents: read`; only the `gradle-bootstrap` job (which commits verification
  metadata) has `contents: write`. Before, every job had `contents: write`.
- Test-signed outputs: every APK in the artifact is named `*-TEST.apk` (renamed and then checked; the step fails if
  one is not), artifact `hamin-TEST-apks`. A release run fails if any APK name contains `TEST`.
- Release-signed outputs: **not uploaded** by default; the run uploads only `SHA256SUMS` and `BUILD_MANIFEST.txt`
  (artifact `hamin-release-checksums`). Uploading the release APKs needs the explicit input
  `upload_release_apks: true`, prints a warning, and keeps the artifact 3 days. Reason: the repository is public,
  and an artifact of a public repository can be downloaded by any signed-in GitHub user.
- Not changed: the fingerprint checks (`HAMIN_RELEASE_CERT_SHA256`, apksigner verification), secret values, the
  key itself, the AAR/native build steps.
- Validation: `actionlint 1.7.12` — no workflow errors; the 8 shellcheck style notes (SC1090, SC2001, SC2002,
  SC2012, SC2034, SC2035, SC2086×2) are the same 8 as before the change.

## Why a protected Environment on top
Repository secrets can be read by any workflow run on any branch by anyone with write access, including a workflow
file edited on a feature branch. An Environment with protection rules gates the secrets behind a human approval
and a branch/tag allow-list, and its secrets are not visible to jobs that do not name it.

## Proposed setup (owner, in GitHub settings — not done)
1. Settings → Environments → **New environment** `hamin-release`.
2. Protection rules:
   - **Required reviewers**: the owner account (optionally "Prevent self-review" off, since the owner is alone).
   - **Deployment branches and tags**: "Selected branches and tags" → only release refs, e.g. tag pattern
     `v*` and branch `main` (or the agreed release branch). Feature branches cannot use the environment.
   - Optional wait timer (e.g. 5 min) to allow cancelling.
3. Move the four secrets: add them as **Environment secrets** of `hamin-release` with the same names and values,
   then delete the four **repository** secrets (after a successful test run). Values and the key stay the same.
4. Workflow change that goes with it (to be done in a reviewed commit after step 1–3, not now — naming an
   environment that does not exist makes GitHub create it unprotected on the first run):
   - Split signing out of the `apk` job: `apk` builds **unsigned** release APKs (or test-signed ones) and uploads
     them as a short-lived internal artifact; a new job `sign-release` with
     `if: inputs.signing == 'release'`, `needs: apk`, `environment: hamin-release`, `permissions: contents: read`
     downloads them, signs with `apksigner` (zipalign + v2/v3), verifies the fingerprint, and outputs checksums.
   - The release APKs leave `sign-release` only as a **draft** GitHub Release (visible to collaborators only until
     published) or not at all; never as a public artifact.
   - Keep `signing: test` as the default.
5. Optional extras: enable v3 signing (allows future key rotation); restrict "Allow GitHub Actions to create and
   approve pull requests" (off); keep "Fork pull request workflows" requiring approval.

## Not in scope here
- The existing release-signed public artifact `hamin-baseline-apks` (id 18081215468, run 52354429153, expires
  2027-01-11 22:49 +0330) was **not** deleted (owner's instruction). Deleting it, or waiting for expiry, is the
  owner's decision.
