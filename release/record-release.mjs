// semantic-release plugin: writes the next release's version and notes to files, so the workflow can create the
// release through the GitHub API (gh release create) instead of semantic-release pushing it.
//
// Why: semantic-release pushes a git-notes ref (refs/notes/semantic-release-vX.Y.Z) after the tag, and GitHub refuses
// that push from this repo's Actions token with a bare "(failed)", though a maintainer's push of a notes ref works and
// the service repo's token pushes them fine. So semantic-release runs with --dry-run (it pushes nothing) and this
// plugin hands over what it worked out. The notes ref only records release channels, which this repo doesn't use.
//
// It's listed after the release-notes generator: each generateNotes step sees the notes built so far.
import { mkdirSync, writeFileSync } from "node:fs";
import { join } from "node:path";

export const generateNotes = (pluginConfig, { cwd, nextRelease, logger }) => {
  const dir = join(cwd, pluginConfig.dir ?? ".release");
  mkdirSync(dir, { recursive: true });
  writeFileSync(join(dir, "version"), nextRelease.version);
  writeFileSync(join(dir, "notes.md"), nextRelease.notes ?? "");
  logger.log(`Recorded release ${nextRelease.gitTag} in ${dir}`);
  return "";
};
