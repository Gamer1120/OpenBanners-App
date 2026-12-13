#!/usr/bin/env python3
"""Push the Google Play store listing graphics from fastlane/metadata/android/<language>/images/ to Play.

For every language folder with an images/ folder, each graphic type found there replaces that type on Play:
icon.png, featureGraphic.png and the files in phoneScreenshots/ (sorted by name, which is their order on Play).
Types without a file in the repo are left alone, as are languages without an images/ folder. Texts are not touched
(that is play_listing.py).

  python3 scripts/play_images.py --dry-run   # upload into a throwaway edit, let Play validate it, delete the edit
  python3 scripts/play_images.py             # upload and commit (goes to Play's review)

Commits with changesInReviewBehavior=ERROR_IF_IN_REVIEW, like play_listing.py: if anything is in review, Play refuses
the commit, nothing is cancelled and the script exits with code 2. Credentials: see playlib.py (never printed).
"""

import argparse
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import playlib  # noqa: E402

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
METADATA = os.path.join(REPO_ROOT, "fastlane", "metadata", "android")
SINGLE = {"icon": "icon.png", "featureGraphic": "featureGraphic.png"}
MULTI = {"phoneScreenshots": "phoneScreenshots"}
CONTENT_TYPES = {".png": "image/png", ".jpg": "image/jpeg", ".jpeg": "image/jpeg"}


def read_repo_images(root=METADATA):
    """{language: {imageType: [paths]}} from the fastlane folders."""
    out = {}
    for lang in sorted(os.listdir(root)):
        d = os.path.join(root, lang, "images")
        if not os.path.isdir(d):
            continue
        types = {}
        for image_type, name in SINGLE.items():
            p = os.path.join(d, name)
            if os.path.isfile(p):
                types[image_type] = [p]
        for image_type, name in MULTI.items():
            sub = os.path.join(d, name)
            if os.path.isdir(sub):
                files = [os.path.join(sub, f) for f in sorted(os.listdir(sub))
                         if os.path.splitext(f)[1].lower() in CONTENT_TYPES]
                if files:
                    types[image_type] = files
        if types:
            out[lang] = types
    return out


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--dry-run", action="store_true", help="validate in a throwaway edit, commit nothing")
    ap.add_argument("--language", action="append", help="only this language (repeatable)")
    args = ap.parse_args(argv)

    repo = read_repo_images()
    if args.language:
        missing = [lang for lang in args.language if lang not in repo]
        if missing:
            raise SystemExit(f"No images folder for: {', '.join(missing)}")
        repo = {lang: repo[lang] for lang in args.language}
    if not repo:
        raise SystemExit("No graphics found under fastlane/metadata/android/*/images/")

    play = playlib.Play()
    edit_id = play.edit_insert()
    committed = False
    try:
        base = f"{playlib.API}/{play.package}/edits/{edit_id}/listings"
        upload = f"{playlib.UPLOAD_API}/{play.package}/edits/{edit_id}/listings"
        for lang, types in repo.items():
            for image_type, paths in types.items():
                play._call("DELETE", f"{base}/{lang}/{image_type}", f"edits.images.deleteall {lang} {image_type}")
                for p in paths:
                    with open(p, "rb") as f:
                        data = f.read()
                    play._call("POST", f"{upload}/{lang}/{image_type}", f"edits.images.upload {lang} {image_type}",
                               data=data, content_type=CONTENT_TYPES[os.path.splitext(p)[1].lower()],
                               params={"uploadType": "media"})
                print(f"  {lang}: {image_type} ({len(paths)} file{'s' if len(paths) != 1 else ''})")

        try:
            if args.dry_run:
                play._call("POST", f"{playlib.API}/{play.package}/edits/{edit_id}:validate", "edits.validate")
                print("Dry run: Play accepted the graphics; edit deleted, nothing committed.")
                return 0
            play.edit_commit(edit_id)  # ERROR_IF_IN_REVIEW: never cancels a running review
        except playlib.PlayError as e:
            if e.status == 403:
                print(f"Refused by Play ({e}). The service account may not publish store listing changes: in Play "
                      "Console → Users and permissions, give it the app permission 'Edit store listing, pricing & "
                      "distribution'. Nothing was committed.", file=sys.stderr)
                return 3
            if e.changes_in_review:
                print("Not committed: other changes are in review on Play. Nothing was cancelled; run this again "
                      "once that review is done.", file=sys.stderr)
                return 2
            raise
        committed = True
        print("Committed the graphics; Play reviews the change before it goes live.")
        return 0
    finally:
        if not committed:
            play.edit_delete(edit_id)


if __name__ == "__main__":
    sys.exit(main())
