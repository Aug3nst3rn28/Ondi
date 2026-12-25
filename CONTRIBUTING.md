# Contributing

Thanks for helping. Changes go into `main` through pull requests.

1. Fork the repository and make a branch.
2. Make one change per pull request.
3. Run `./gradlew :domain:test :app:testDebugUnitTest :data:testDebugUnitTest`.
4. Open a pull request. The maintainer reviews it before it is merged.

## Rules

- **No personal data.** In tests and screenshots, replace names, card and account numbers, addresses and shop details.
- **No internet permission.** It is the app's main promise.
- New text goes in all three `strings.xml` files (English, Malay, Chinese).
- A new alert wording or receipt layout needs a test with a made-up example.

Where things are: [developer notes](docs/DEVELOPMENT.md).
