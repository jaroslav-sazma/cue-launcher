<!-- One concern per pull request. A security fix is coordinated privately first: SECURITY.md. -->

## What and why

## Checklist

- [ ] `./gradlew test detekt lintRelease :engine:lint :wearcontract:lint` passes
- [ ] `./gradlew verifyDebugMergedManifest licensee` passes, with `verifyReleaseDependencyFloors`
  when a dependency changed and `verifyDebugScreenshots` when the look of the phone launcher or the
  reader did
- [ ] New or changed strings are in both `values/strings.xml` and `values-cs/strings.xml` of their
  module
- [ ] `README.md` and `CONTRIBUTING.md` reviewed and updated where the change touches them
- [ ] `docs/scenario-format.md` updated if the scenario JSON changed
- [ ] `SECURITY.md`, `docs/security.md` and `PRIVACY.md` updated if a security mechanism, an entry
  point, a data flow or an accepted risk changed
- [ ] Commit messages follow Conventional Commits, in English
