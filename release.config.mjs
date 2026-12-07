// semantic-release config: every push to main that passes the gate is a candidate spec release, tagged vX.Y.Z from the
// Conventional Commits since the last tag. The service repo pins a tag in acceptance.version and Renovate bumps it.
// The git tag is the only record of the version: nothing is committed back to main.
//
// CI runs this with --dry-run: semantic-release works out the version and notes, release/record-release.mjs writes
// them to .release/, and the workflow creates the tag and GitHub Release with gh (see that plugin for why).
//
// What releases:
//   - a breaking change (feat!:, or BREAKING CHANGE: in the body): major
//   - feat: (harness: DSL, drivers, environments) and test: (specs: new, changed or un-pended): minor. A spec change
//     is new behaviour the services must meet, so it releases even though semantic-release skips test: by default
//   - fix: patch
//   - docs:, ci:, chore:, refactor:, build:: no release
const preset = "conventionalcommits";

const types = [
  { type: "feat", section: "Harness" },
  { type: "test", section: "Specs" },
  { type: "fix", section: "Fixes" },
];

export default {
  branches: ["main"],
  tagFormat: "v${version}",
  plugins: [
    // A commit that matches a custom rule skips the default ones, so breaking changes are restated here
    ["@semantic-release/commit-analyzer", {
      preset,
      releaseRules: [{ breaking: true, release: "major" }, { type: "test", release: "minor" }],
    }],
    ["@semantic-release/release-notes-generator", { preset, presetConfig: { types } }],
    "./release/record-release.mjs",
  ],
};
