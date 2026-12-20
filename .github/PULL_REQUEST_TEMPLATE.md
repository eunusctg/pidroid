## Summary

<!-- Briefly describe what changed and why. -->

## Type of Change

- [ ] New feature or self-hosted app/CMS
- [ ] Bug fix
- [ ] UI / visual polish
- [ ] Documentation / GitHub workflow
- [ ] Tests / refactor

## Verification Checklist

- [ ] `node --test tests/*.test.cjs` checked
- [ ] Android code compiles and unit tests pass (`./gradlew testDebugUnitTest compileDebugKotlin`)
- [ ] `app/src/main/assets/apps.json`, `resources.json`, and `README.md` kept in sync (if catalog changed)
- [ ] All user-facing strings added to all supported locales under `app/src/main/res/values*/strings.xml`
- [ ] No secrets, keystores, or personal tokens committed

## Testing Notes

<!-- Note what was verified via automated tests vs on a physical phone or emulator. -->
