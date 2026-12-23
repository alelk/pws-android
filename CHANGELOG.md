# PWS Android

## [3.8.2-rc.1](https://github.com/alelk/pws-android/compare/v3.8.1...v3.8.2-rc.1) (2026-12-23)


### Bug Fixes

* **adapters:** propagate coroutine cancellation, no error report on cancelled install (step 11.2) ([3cd32ed](https://github.com/alelk/pws-android/commit/3cd32ed9ba12708cce696503539461c7101f00a9))
* **backup:** keep the pending restore file when the restore was refused (step 16.2, R16A-1) ([0d0ecd8](https://github.com/alelk/pws-android/commit/0d0ecd835a08881ee32f2ea8b16c1fb9ee52f9bc))
* update pws-core version ([6716b0a](https://github.com/alelk/pws-android/commit/6716b0adefe4271b57d9b4488db4253f08ea2e32))

## [3.8.1](https://github.com/alelk/pws-android/compare/v3.8.0...v3.8.1) (2026-11-02)


### Bug Fixes

* update app version ([b43f02a](https://github.com/alelk/pws-android/commit/b43f02a75ac2f3ce58d648fa9e3e58d7ac17bdd6))

# [3.8.0](https://github.com/alelk/pws-android/compare/v3.7.1...v3.8.0) (2026-10-28)


### Bug Fixes

* **android:** sanitize system search suggestions query ([e9679ee](https://github.com/alelk/pws-android/commit/e9679ee9b0a1d6e07145ea3dc4fd2136e0ead34e))
* fix build issues ([d34c198](https://github.com/alelk/pws-android/commit/d34c198fdd4d52ea33d7a60db875c845c429cb97))
* fix ci ([fd55853](https://github.com/alelk/pws-android/commit/fd558538ccb92767fb3c04223a14d113ee10b5cc))
* **test:** isolate db-android test databases from parallel flavor runs ([8101377](https://github.com/alelk/pws-android/commit/81013779d2b5077dfdcc63a3a53bbca1142fc745))


### Features

* **app:** add Android startup tasks behind the migration gate ([815bede](https://github.com/alelk/pws-android/commit/815bede685a7e177d75148345654469cba15ac2e))
* **app:** add DataStore-backed user preferences repository ([29e2c83](https://github.com/alelk/pws-android/commit/29e2c836791a5347b2ceaa9350e86732df959413))
* **db:** build PwsDatabase via withPwsSchema() (schema v16) ([da068f0](https://github.com/alelk/pws-android/commit/da068f01dbe43312b12129733d2d9ad745749182))
* support rustore flavor ([d547029](https://github.com/alelk/pws-android/commit/d547029eac9528471bf6ab241b2578566f37eab4))

# [3.8.0-rc.2](https://github.com/alelk/pws-android/compare/v3.8.0-rc.1...v3.8.0-rc.2) (2026-10-28)


### Bug Fixes

* **android:** sanitize system search suggestions query ([e9679ee](https://github.com/alelk/pws-android/commit/e9679ee9b0a1d6e07145ea3dc4fd2136e0ead34e))
* fix build issues ([d34c198](https://github.com/alelk/pws-android/commit/d34c198fdd4d52ea33d7a60db875c845c429cb97))
* fix ci ([fd55853](https://github.com/alelk/pws-android/commit/fd558538ccb92767fb3c04223a14d113ee10b5cc))
* **test:** isolate db-android test databases from parallel flavor runs ([8101377](https://github.com/alelk/pws-android/commit/81013779d2b5077dfdcc63a3a53bbca1142fc745))


### Features

* **app:** add Android startup tasks behind the migration gate ([815bede](https://github.com/alelk/pws-android/commit/815bede685a7e177d75148345654469cba15ac2e))
* **app:** add DataStore-backed user preferences repository ([29e2c83](https://github.com/alelk/pws-android/commit/29e2c836791a5347b2ceaa9350e86732df959413))
* **db:** build PwsDatabase via withPwsSchema() (schema v16) ([da068f0](https://github.com/alelk/pws-android/commit/da068f01dbe43312b12129733d2d9ad745749182))

# [3.8.0-rc.1](https://github.com/alelk/pws-android/compare/v3.7.1...v3.8.0-rc.1) (2026-09-29)


### Features

* support rustore flavor ([d547029](https://github.com/alelk/pws-android/commit/d547029eac9528471bf6ab241b2578566f37eab4))

## [3.7.1](https://github.com/alelk/pws-android/compare/v3.7.0...v3.7.1) (2026-09-11)


### Bug Fixes

* **db-android:** restore androidx.core-ktx after removing android.material ([6049698](https://github.com/alelk/pws-android/commit/60496983a9d063179044a79495c17fc2fc728e2b))
* update app version ([39c87cf](https://github.com/alelk/pws-android/commit/39c87cf29f34eb41e11aab7bf234964759026d3f))


### Performance Improvements

* **build:** drop dead android.material and androidx.appcompat dependencies ([3693b88](https://github.com/alelk/pws-android/commit/3693b88064ac4e8f27dbe4ade7eda189f50eb0b3))
* **build:** remove blanket R8 keep rules, scope RuStore rules to its flavor ([09dc030](https://github.com/alelk/pws-android/commit/09dc0304cd84f1056b603eaed533f9df21a75172))

## [3.7.1-rc.1](https://github.com/alelk/pws-android/compare/v3.7.0...v3.7.1-rc.1) (2026-09-11)


### Bug Fixes

* **db-android:** restore androidx.core-ktx after removing android.material ([6049698](https://github.com/alelk/pws-android/commit/60496983a9d063179044a79495c17fc2fc728e2b))
* update app version ([39c87cf](https://github.com/alelk/pws-android/commit/39c87cf29f34eb41e11aab7bf234964759026d3f))


### Performance Improvements

* **build:** drop dead android.material and androidx.appcompat dependencies ([3693b88](https://github.com/alelk/pws-android/commit/3693b88064ac4e8f27dbe4ade7eda189f50eb0b3))
* **build:** remove blanket R8 keep rules, scope RuStore rules to its flavor ([09dc030](https://github.com/alelk/pws-android/commit/09dc0304cd84f1056b603eaed533f9df21a75172))

# [3.7.0](https://github.com/alelk/pws-android/compare/v3.6.0...v3.7.0) (2026-09-02)


### Bug Fixes

* fix rustore payment sdk issue ([e7b0203](https://github.com/alelk/pws-android/commit/e7b02039e36b0e7fadadd2ed2c7790cc3e6e5649))


### Features

* prepare uk build variant ([80b9bee](https://github.com/alelk/pws-android/commit/80b9beeef7281d649476c0bede4ddd7e40ca9161))
* update sdk version ([e6a72e4](https://github.com/alelk/pws-android/commit/e6a72e4dc8b2deff86ebf591f5387f44f26fd3b0))

# [3.7.0-rc.2](https://github.com/alelk/pws-android/compare/v3.7.0-rc.1...v3.7.0-rc.2) (2026-09-02)


### Bug Fixes

* fix rustore payment sdk issue ([e7b0203](https://github.com/alelk/pws-android/commit/e7b02039e36b0e7fadadd2ed2c7790cc3e6e5649))


### Features

* prepare uk build variant ([80b9bee](https://github.com/alelk/pws-android/commit/80b9beeef7281d649476c0bede4ddd7e40ca9161))

# [3.7.0-rc.1](https://github.com/alelk/pws-android/compare/v3.6.0...v3.7.0-rc.1) (2026-08-28)


### Features

* update sdk version ([e6a72e4](https://github.com/alelk/pws-android/commit/e6a72e4dc8b2deff86ebf591f5387f44f26fd3b0))

# [3.6.0](https://github.com/alelk/pws-android/compare/v3.5.0...v3.6.0) (2026-08-18)


### Bug Fixes

* fix appmetrica monitoring ([bc2e71d](https://github.com/alelk/pws-android/commit/bc2e71debdaf29b743f7b28002050b380c46f8ef))
* fix db crash ([ca8db7e](https://github.com/alelk/pws-android/commit/ca8db7e62d631d08770c572c6d862082de2b2d36))


### Features

* implement observability ([3da50e6](https://github.com/alelk/pws-android/commit/3da50e634934b4d48e28b35092814c9cbca9ed7f))
* monetization mode ([d9b3abf](https://github.com/alelk/pws-android/commit/d9b3abffc04832c0b31795dce93537588e677952))
* premium gate ([a9a9d48](https://github.com/alelk/pws-android/commit/a9a9d48b00679e1147cdff01fc115f78c70e132d))
* provide books with assets ([a97f69b](https://github.com/alelk/pws-android/commit/a97f69b6dd90f10cb9d12ffffccee6cf0370c2a4))
* update onboarding screen ([c3773c8](https://github.com/alelk/pws-android/commit/c3773c88f6464dd5cbd2362ebd2781bc8b5046f1))

# [3.6.0-rc.3](https://github.com/alelk/pws-android/compare/v3.6.0-rc.2...v3.6.0-rc.3) (2026-08-18)


### Features

* update onboarding screen ([c3773c8](https://github.com/alelk/pws-android/commit/c3773c88f6464dd5cbd2362ebd2781bc8b5046f1))

# [3.6.0-rc.2](https://github.com/alelk/pws-android/compare/v3.6.0-rc.1...v3.6.0-rc.2) (2026-08-11)


### Bug Fixes

* fix db crash ([ca8db7e](https://github.com/alelk/pws-android/commit/ca8db7e62d631d08770c572c6d862082de2b2d36))

# [3.6.0-rc.1](https://github.com/alelk/pws-android/compare/v3.5.0...v3.6.0-rc.1) (2026-08-10)


### Bug Fixes

* fix appmetrica monitoring ([bc2e71d](https://github.com/alelk/pws-android/commit/bc2e71debdaf29b743f7b28002050b380c46f8ef))


### Features

* implement observability ([3da50e6](https://github.com/alelk/pws-android/commit/3da50e634934b4d48e28b35092814c9cbca9ed7f))
* monetization mode ([d9b3abf](https://github.com/alelk/pws-android/commit/d9b3abffc04832c0b31795dce93537588e677952))
* premium gate ([a9a9d48](https://github.com/alelk/pws-android/commit/a9a9d48b00679e1147cdff01fc115f78c70e132d))
* provide books with assets ([a97f69b](https://github.com/alelk/pws-android/commit/a97f69b6dd90f10cb9d12ffffccee6cf0370c2a4))

# [3.5.0](https://github.com/alelk/pws-android/compare/v3.4.1...v3.5.0) (2026-07-27)


### Bug Fixes

* Fix e2e tests ([bc6f53c](https://github.com/alelk/pws-android/commit/bc6f53c92e0bb0cd583a0b2c52d56b8f953819a1))


### Features

* Fetch catalogs in parallel ([0b22edf](https://github.com/alelk/pws-android/commit/0b22edf5fc23440473f07e92d61a4bb10d46d873))

# [3.5.0-rc.1](https://github.com/alelk/pws-android/compare/v3.4.2-rc.1...v3.5.0-rc.1) (2026-07-24)


### Features

* Fetch catalogs in parallel ([0b22edf](https://github.com/alelk/pws-android/commit/0b22edf5fc23440473f07e92d61a4bb10d46d873))

## [3.4.2-rc.1](https://github.com/alelk/pws-android/compare/v3.4.1...v3.4.2-rc.1) (2026-07-23)


### Bug Fixes

* Fix e2e tests ([bc6f53c](https://github.com/alelk/pws-android/commit/bc6f53c92e0bb0cd583a0b2c52d56b8f953819a1))

## [3.4.1](https://github.com/alelk/pws-android/compare/v3.4.0...v3.4.1) (2026-07-11)


### Bug Fixes

* Fix app build issue ([31b7432](https://github.com/alelk/pws-android/commit/31b74328794fa5ab70673215c6933419e4df1833))

# [3.4.0](https://github.com/alelk/pws-android/compare/v3.3.0...v3.4.0) (2026-07-11)


### Bug Fixes

* Fix db migration issue (do not use main thread) ([e73fd7c](https://github.com/alelk/pws-android/commit/e73fd7c7d5f3cf6b111dda5c6613cb7d2c7462a6))
* Fix e2e tests ([3c793bb](https://github.com/alelk/pws-android/commit/3c793bbb4a6d06b25124f1133de27cb2480d6d3e))
* Fix failed tests ([8fb7bd5](https://github.com/alelk/pws-android/commit/8fb7bd594bfe0de2d77a7c1c070fce90176faeb2))
* Remove obsolete db callbacks ([c778295](https://github.com/alelk/pws-android/commit/c77829590d2dc5e7bbb1ed56602471622622a060))


### Features

* Implement onboarding screen ([c4c8fdc](https://github.com/alelk/pws-android/commit/c4c8fdcabf3dcf82256e299ae0f1f8e439bfd2cc))
* Install book bundles from remote catalog ([c490843](https://github.com/alelk/pws-android/commit/c490843a2b6263507a2c6c04bef7fcc811bf6cec))
* Onboarding screen ([64fe881](https://github.com/alelk/pws-android/commit/64fe88199be1f7afcafa792b6a1df054b06485ec))
* Update app design ([7cebd3a](https://github.com/alelk/pws-android/commit/7cebd3a46df07e310e837d4661f557dce6931062))

# [3.4.0-rc.4](https://github.com/alelk/pws-android/compare/v3.4.0-rc.3...v3.4.0-rc.4) (2026-07-11)


### Bug Fixes

* Fix e2e tests ([3c793bb](https://github.com/alelk/pws-android/commit/3c793bbb4a6d06b25124f1133de27cb2480d6d3e))

# [3.4.0-rc.3](https://github.com/alelk/pws-android/compare/v3.4.0-rc.2...v3.4.0-rc.3) (2026-07-10)


### Bug Fixes

* Fix db migration issue (do not use main thread) ([e73fd7c](https://github.com/alelk/pws-android/commit/e73fd7c7d5f3cf6b111dda5c6613cb7d2c7462a6))
* Fix failed tests ([8fb7bd5](https://github.com/alelk/pws-android/commit/8fb7bd594bfe0de2d77a7c1c070fce90176faeb2))
* Remove obsolete db callbacks ([c778295](https://github.com/alelk/pws-android/commit/c77829590d2dc5e7bbb1ed56602471622622a060))


### Features

* Implement onboarding screen ([c4c8fdc](https://github.com/alelk/pws-android/commit/c4c8fdcabf3dcf82256e299ae0f1f8e439bfd2cc))
* Onboarding screen ([64fe881](https://github.com/alelk/pws-android/commit/64fe88199be1f7afcafa792b6a1df054b06485ec))

# [3.4.0-rc.2](https://github.com/alelk/pws-android/compare/v3.4.0-rc.1...v3.4.0-rc.2) (2026-07-03)


### Features

* Update app design ([7cebd3a](https://github.com/alelk/pws-android/commit/7cebd3a46df07e310e837d4661f557dce6931062))

# [3.4.0-rc.1](https://github.com/alelk/pws-android/compare/v3.3.0...v3.4.0-rc.1) (2026-07-01)


### Features

* Install book bundles from remote catalog ([c490843](https://github.com/alelk/pws-android/commit/c490843a2b6263507a2c6c04bef7fcc811bf6cec))

# [3.3.0](https://github.com/alelk/pws-android/compare/v3.2.0...v3.3.0) (2026-06-27)


### Bug Fixes

* Fix backup export issue ([f8cb25f](https://github.com/alelk/pws-android/commit/f8cb25f2829390dcd0252bb371e913270dcbef89))
* fix ci build issue ([0b57f6e](https://github.com/alelk/pws-android/commit/0b57f6e5a030c0cc3fe2e9aa22b12a71396cf417))
* Update libraries ([42bcb6e](https://github.com/alelk/pws-android/commit/42bcb6e2750a6a088fd811c8cfb0df7d94552cc9))
* Update readme ([0b48df8](https://github.com/alelk/pws-android/commit/0b48df833507a94ab598c0ee7b069884b96d2470))


### Features

* Implement pluggable books ([93c72ab](https://github.com/alelk/pws-android/commit/93c72ab53ac813dfd41df40bb78bbb96ffa27c6f))
* Implement user data backup ([4fd5b89](https://github.com/alelk/pws-android/commit/4fd5b89e85213b9675564eb8fab9f69c3d7d6838))
* improve ui ([99670e7](https://github.com/alelk/pws-android/commit/99670e769b60e81943e10813c546a0f5bd54f853))
* Reimplement key manager ([00c43f7](https://github.com/alelk/pws-android/commit/00c43f78fe7882cdf3449918ac64da8368f6ae19))

# [3.3.0-rc.4](https://github.com/alelk/pws-android/compare/v3.3.0-rc.3...v3.3.0-rc.4) (2026-06-27)


### Bug Fixes

* Fix backup export issue ([f8cb25f](https://github.com/alelk/pws-android/commit/f8cb25f2829390dcd0252bb371e913270dcbef89))

# [3.3.0-rc.3](https://github.com/alelk/pws-android/compare/v3.3.0-rc.2...v3.3.0-rc.3) (2026-06-26)


### Features

* Implement user data backup ([4fd5b89](https://github.com/alelk/pws-android/commit/4fd5b89e85213b9675564eb8fab9f69c3d7d6838))

# [3.3.0-rc.2](https://github.com/alelk/pws-android/compare/v3.3.0-rc.1...v3.3.0-rc.2) (2026-06-25)


### Bug Fixes

* Update libraries ([42bcb6e](https://github.com/alelk/pws-android/commit/42bcb6e2750a6a088fd811c8cfb0df7d94552cc9))


### Features

* Reimplement key manager ([00c43f7](https://github.com/alelk/pws-android/commit/00c43f78fe7882cdf3449918ac64da8368f6ae19))

# [3.3.0-rc.1](https://github.com/alelk/pws-android/compare/v3.2.0...v3.3.0-rc.1) (2026-06-20)


### Bug Fixes

* fix ci build issue ([0b57f6e](https://github.com/alelk/pws-android/commit/0b57f6e5a030c0cc3fe2e9aa22b12a71396cf417))


### Features

* Implement pluggable books ([93c72ab](https://github.com/alelk/pws-android/commit/93c72ab53ac813dfd41df40bb78bbb96ffa27c6f))
* improve ui ([99670e7](https://github.com/alelk/pws-android/commit/99670e769b60e81943e10813c546a0f5bd54f853))

# [3.2.0](https://github.com/alelk/pws-android/compare/v3.1.0...v3.2.0) (2026-06-18)


### Bug Fixes

* fix app start issue ([07d4310](https://github.com/alelk/pws-android/commit/07d431059519976579f89830edf8f7dd70081d5f))
* fix db init issue ([6caf344](https://github.com/alelk/pws-android/commit/6caf344c356b80bf678efcc2520ee0e22bc30c20))
* fix db init issue ([3eb8001](https://github.com/alelk/pws-android/commit/3eb80015b1a52b6a92af7dc595f593e57e87d834))
* fix migrate from prev db ([d85420f](https://github.com/alelk/pws-android/commit/d85420fd598d3609ef3a91e330fae20090f449cd))
* fix ui issues ([7fb236a](https://github.com/alelk/pws-android/commit/7fb236a5c9f1eb0cbac126889ef2c5f6b6987daf))
* update database version ([d8f053b](https://github.com/alelk/pws-android/commit/d8f053beedc7d4017ac4becc530acbb78ec65f65))


### Features

* implement data protection ([e25cd6a](https://github.com/alelk/pws-android/commit/e25cd6a497d290e9f2c21d700fb119f2e4b218dc))
* implement data protection ([1920682](https://github.com/alelk/pws-android/commit/1920682a21f425ffe69af7dd450536361f8fafb5))
* update database ([cf8e219](https://github.com/alelk/pws-android/commit/cf8e219f003cd0824e11546bf4c0506f8358fed9))

# [3.2.0-rc.8](https://github.com/alelk/pws-android/compare/v3.2.0-rc.7...v3.2.0-rc.8) (2026-06-18)


### Bug Fixes

* fix migrate from prev db ([d85420f](https://github.com/alelk/pws-android/commit/d85420fd598d3609ef3a91e330fae20090f449cd))

# [3.2.0-rc.7](https://github.com/alelk/pws-android/compare/v3.2.0-rc.6...v3.2.0-rc.7) (2026-06-17)


### Bug Fixes

* fix ui issues ([7fb236a](https://github.com/alelk/pws-android/commit/7fb236a5c9f1eb0cbac126889ef2c5f6b6987daf))

# [3.2.0-rc.6](https://github.com/alelk/pws-android/compare/v3.2.0-rc.5...v3.2.0-rc.6) (2026-06-16)


### Bug Fixes

* fix db init issue ([6caf344](https://github.com/alelk/pws-android/commit/6caf344c356b80bf678efcc2520ee0e22bc30c20))

# [3.2.0-rc.5](https://github.com/alelk/pws-android/compare/v3.2.0-rc.4...v3.2.0-rc.5) (2026-06-15)


### Bug Fixes

* fix db init issue ([3eb8001](https://github.com/alelk/pws-android/commit/3eb80015b1a52b6a92af7dc595f593e57e87d834))

# [3.2.0-rc.4](https://github.com/alelk/pws-android/compare/v3.2.0-rc.3...v3.2.0-rc.4) (2026-06-15)


### Bug Fixes

* fix app start issue ([07d4310](https://github.com/alelk/pws-android/commit/07d431059519976579f89830edf8f7dd70081d5f))

# [3.2.0-rc.3](https://github.com/alelk/pws-android/compare/v3.2.0-rc.2...v3.2.0-rc.3) (2026-06-15)


### Features

* update database ([cf8e219](https://github.com/alelk/pws-android/commit/cf8e219f003cd0824e11546bf4c0506f8358fed9))

# [3.2.0-rc.2](https://github.com/alelk/pws-android/compare/v3.2.0-rc.1...v3.2.0-rc.2) (2026-06-15)


### Bug Fixes

* update database version ([d8f053b](https://github.com/alelk/pws-android/commit/d8f053beedc7d4017ac4becc530acbb78ec65f65))

# [3.2.0-rc.1](https://github.com/alelk/pws-android/compare/v3.1.0...v3.2.0-rc.1) (2026-06-15)


### Features

* implement data protection ([e25cd6a](https://github.com/alelk/pws-android/commit/e25cd6a497d290e9f2c21d700fb119f2e4b218dc))
* implement data protection ([1920682](https://github.com/alelk/pws-android/commit/1920682a21f425ffe69af7dd450536361f8fafb5))

# [3.1.0](https://github.com/alelk/pws-android/compare/v3.0.1...v3.1.0) (2026-05-07)


### Features

* add donation prompt feature with UI components and logic ([2187d06](https://github.com/alelk/pws-android/commit/2187d0687612218e8c5b1f40d11a690c4a8cae4c))

# [3.1.0-rc.1](https://github.com/alelk/pws-android/compare/v3.0.1...v3.1.0-rc.1) (2026-05-05)


### Features

* add donation prompt feature with UI components and logic ([2187d06](https://github.com/alelk/pws-android/commit/2187d0687612218e8c5b1f40d11a690c4a8cae4c))

## [3.0.1](https://github.com/alelk/pws-android/compare/v3.0.0...v3.0.1) (2026-05-04)


### Bug Fixes

* use GH_TOKEN (PAT) for gh CLI to access private pws-docs repo ([ebf3081](https://github.com/alelk/pws-android/commit/ebf308124bb40f350f2fadf32cd6b18d25a5d9cf))

# [3.0.0](https://github.com/alelk/pws-android/compare/v2.3.1...v3.0.0) (2026-05-04)


* feat(compose)!: Release new app version: kotlin compose kmp ([#88](https://github.com/alelk/pws-android/issues/88)) ([d46f77f](https://github.com/alelk/pws-android/commit/d46f77faa10b000c561501d5eef54e9bec2ab37e))


### BREAKING CHANGES

* new ui

# [2.4.0-rc.3](https://github.com/alelk/pws-android/compare/v2.4.0-rc.2...v2.4.0-rc.3) (2026-05-04)


### Bug Fixes

* Add TransactionRunner provision and update UpdateBookStatisticUseCase to use it ([caa841e](https://github.com/alelk/pws-android/commit/caa841ef76a32fa3c025b4c9949fa82b436a57d6))


### Features

* Add end-to-end tests for settings navigation, number search, favorites management, and search suggestions ([25a9c7c](https://github.com/alelk/pws-android/commit/25a9c7c88b6759087718b13e688ce237e47983ce))
* Add script to fetch and extract database assets, update db version, and modify .gitignore ([742e42b](https://github.com/alelk/pws-android/commit/742e42b19fd56389762b723aa61814cc64ffe56c))
* Add smoke tests for app launch, search functionality, and navigation tabs ([6dc9c3e](https://github.com/alelk/pws-android/commit/6dc9c3e7574271241821515c19ac285d95afc22c))

# [2.4.0-rc.2](https://github.com/alelk/pws-android/compare/v2.4.0-rc.1...v2.4.0-rc.2) (2026-04-30)


### Features

* Add backup/restore, theme and display preferences, update dependencies, and switch to PolyForm Noncommercial license ([d72e8bd](https://github.com/alelk/pws-android/commit/d72e8bdbf8f04a0f4c6c5c46d3b9333d850cebd5))

# [2.4.0-rc.1](https://github.com/alelk/pws-android/compare/v2.3.1...v2.4.0-rc.1) (2026-04-28)


### Features

* Add initial Compose setup and application structure ([91cc5b8](https://github.com/alelk/pws-android/commit/91cc5b8eb700681e0e97dd0b5436633907aeaf09))

## [2.3.1](https://github.com/alelk/pws-android/compare/v2.3.0...v2.3.1) (2026-03-28)


### Bug Fixes

* Migrate data from db v2.0.0 ([0e9b98e](https://github.com/alelk/pws-android/commit/0e9b98e5e453d3993c3565c6558007c505b8ed27))

# [2.3.0](https://github.com/alelk/pws-android/compare/v2.2.1...v2.3.0) (2026-03-28)


### Bug Fixes

* Disable rustore navigation link ([42e9549](https://github.com/alelk/pws-android/commit/42e95491cae128958d91300b377cf9f4bede6bd9))
* spip database tests ([c6b06bd](https://github.com/alelk/pws-android/commit/c6b06bd9e9f4634dece95ec87c0b499595492fcf))
* Update core libraries version ([7a8e8f8](https://github.com/alelk/pws-android/commit/7a8e8f88dde249f0e342b88debc470ffef4bb1cf))


### Features

* **payment:** Implement rustore payment functionality ([988a86f](https://github.com/alelk/pws-android/commit/988a86f2c2b4506cf5c98069f2bb864c6bee4d5f))
* Update song cover ([3583631](https://github.com/alelk/pws-android/commit/358363182e85025e4080b1ee76f82678d3afe0a7))
* upgrade to database version 3.0.0 and update core libraries ([99114cd](https://github.com/alelk/pws-android/commit/99114cd8831beca553ac189e13dd2d18642bb62a))

# [2.3.0-rc.3](https://github.com/alelk/pws-android/compare/v2.3.0-rc.2...v2.3.0-rc.3) (2026-03-28)


### Features

* Update song cover ([3583631](https://github.com/alelk/pws-android/commit/358363182e85025e4080b1ee76f82678d3afe0a7))

# [2.3.0-rc.2](https://github.com/alelk/pws-android/compare/v2.3.0-rc.1...v2.3.0-rc.2) (2026-03-28)


### Bug Fixes

* Update core libraries version ([7a8e8f8](https://github.com/alelk/pws-android/commit/7a8e8f88dde249f0e342b88debc470ffef4bb1cf))


### Features

* upgrade to database version 3.0.0 and update core libraries ([99114cd](https://github.com/alelk/pws-android/commit/99114cd8831beca553ac189e13dd2d18642bb62a))

# [2.3.0-rc.1](https://github.com/alelk/pws-android/compare/v2.2.1...v2.3.0-rc.1) (2025-12-08)


### Bug Fixes

* spip database tests ([c6b06bd](https://github.com/alelk/pws-android/commit/c6b06bd9e9f4634dece95ec87c0b499595492fcf))


### Features

* **payment:** Implement rustore payment functionality ([988a86f](https://github.com/alelk/pws-android/commit/988a86f2c2b4506cf5c98069f2bb864c6bee4d5f))

## [2.2.1](https://github.com/alelk/pws-android/compare/v2.2.0...v2.2.1) (2025-12-03)



### Bug Fixes

* Update android gradle plugin version ([c27263d](https://github.com/alelk/pws-android/commit/c27263dd5131ecc83b5710a878eaeaaeef80f4b0))

# [2.2.0](https://github.com/alelk/pws-android/compare/v2.1.0...v2.2.0) (2025-12-03)


### Bug Fixes

* **backup:** fix backups ([44045ad](https://github.com/alelk/pws-android/commit/44045ad92f7ee70ae0165c57a7f4ef01c9c84bcd))
* **backup:** fix backups ([f0291d8](https://github.com/alelk/pws-android/commit/f0291d8413948a5122678b8e97967c2b8bebb43d))
* **build:** Fix intellij idea build. ([fda8995](https://github.com/alelk/pws-android/commit/fda8995903b4eac17b35194a0506626d1bddc708))
* **database:** fix database issue: when tag is updated, all tag's song references deleting ([6237db2](https://github.com/alelk/pws-android/commit/6237db2e12a9da22f4e5b73aa14eb262e4cdd23b))
* **database:** fix database native build ([aa5feef](https://github.com/alelk/pws-android/commit/aa5feef5b6122076232a1970ea225770753d116a))
* **database:** fix database native build ([f0adc89](https://github.com/alelk/pws-android/commit/f0adc89d9705c4d9f9a5dd81b3de76f6bbae43e5))
* **domain:** fix CreateSongCommand ([fe362f4](https://github.com/alelk/pws-android/commit/fe362f4389749d6a5cdebf9ad809598662355ad7))
* fix build issues ([1a808b4](https://github.com/alelk/pws-android/commit/1a808b4991c0b5c9b8e707946bffedc2cf9b3249))
* fix github packages publication ([1257918](https://github.com/alelk/pws-android/commit/12579183e756884e0028b6a229f131a9cf66f614))
* **project:** app module packages refactoring ([31fafba](https://github.com/alelk/pws-android/commit/31fafba013580671443a6355a535c0dcceeecd30))
* **project:** update dependencies ([#78](https://github.com/alelk/pws-android/issues/78)) ([7e5a911](https://github.com/alelk/pws-android/commit/7e5a911875c9ba76fb0b422e6e83f16d10ed6fc4))
* **test:** Add song number link arb ([d20d4d2](https://github.com/alelk/pws-android/commit/d20d4d2769ade11d82ec78374d24b7827c739398))


### Features

* **database:** implement database migrator for pws db v2.0.0 ([0df77c4](https://github.com/alelk/pws-android/commit/0df77c4c3c063444f3eb20982d7a639c983c4519))
* **domain, database:** domain refactoring; database module refactoring ([#82](https://github.com/alelk/pws-android/issues/82)) ([842da76](https://github.com/alelk/pws-android/commit/842da769a158886e40590e9d95f57e7b10cfab93))
* **domain:** add book and song use cases ([35e3411](https://github.com/alelk/pws-android/commit/35e3411bb8d16d1b9b4376545e0ebfe603c8d2c0))
* **domain:** add hasChanges() method into UpdateBookCommand model ([bafb5b8](https://github.com/alelk/pws-android/commit/bafb5b86776662de17350e900e0151397e0ba404))
* **domain:** add interfaces: Song repositories ([c509dfb](https://github.com/alelk/pws-android/commit/c509dfb4b4d568f2287245901d96f34634e19305))
* **domain:** Add song number use cases ([2de61b3](https://github.com/alelk/pws-android/commit/2de61b376ba7a08ad85ab023aa3ed370d017ea7a))
* **domain:** add song use cases ([21e4daf](https://github.com/alelk/pws-android/commit/21e4daf2815e746be63bcf748ec4c9dda4be6bfb))
* **domain:** book repository interfaces refactoring ([42f1e57](https://github.com/alelk/pws-android/commit/42f1e574cb257ba9fd9f95b561cebabbbf39e157))
* **domain:** Improve optional field api: add getOrElse helper method ([3652819](https://github.com/alelk/pws-android/commit/3652819a316557b942de5067728bb804925c49f3))
* **domain:** make some domain types comparable ([7f296c5](https://github.com/alelk/pws-android/commit/7f296c5bea4f85f8f502e1a066f36d0fc230c59d))
* **domain:** Reimplement CreateResourcesResult domain model. ([680b786](https://github.com/alelk/pws-android/commit/680b786f32c21b209cad531801371e9520bf5756))
* **domain:** Reimplement song creation use case ([c73eb32](https://github.com/alelk/pws-android/commit/c73eb32779446e1deaa3c2099fe5e086c8a78f6f))
* **domain:** Update book repositories and use cases ([023fb36](https://github.com/alelk/pws-android/commit/023fb36b9a690f31f6ab34fe72c9d0393929efdc))
* **domain:** Update OptionalField api: add forEach method ([8db2dd8](https://github.com/alelk/pws-android/commit/8db2dd8f48006880852be02d2ec808f83aa2bc41))
* **domain:** Update Song use cases and repositories ([288e2ce](https://github.com/alelk/pws-android/commit/288e2cec36fa593bf4245b36bc3caefb83e6751b))
* **repository:** implement book and bookstatistic repositories ([#83](https://github.com/alelk/pws-android/issues/83)) ([fa21ae6](https://github.com/alelk/pws-android/commit/fa21ae6f1eb3057d3f90804a690cfe4fac1dbecc))

# [2.2.0-rc.14](https://github.com/alelk/pws-android/compare/v2.2.0-rc.13...v2.2.0-rc.14) (2025-12-02)


### Bug Fixes

* **build:** Fix intellij idea build. ([fda8995](https://github.com/alelk/pws-android/commit/fda8995903b4eac17b35194a0506626d1bddc708))

# [2.2.0-rc.13](https://github.com/alelk/pws-android/compare/v2.2.0-rc.12...v2.2.0-rc.13) (2025-11-27)


### Features

* **domain:** Reimplement CreateResourcesResult domain model. ([680b786](https://github.com/alelk/pws-android/commit/680b786f32c21b209cad531801371e9520bf5756))

# [2.2.0-rc.12](https://github.com/alelk/pws-android/compare/v2.2.0-rc.11...v2.2.0-rc.12) (2025-11-27)


### Features

* **domain:** Improve optional field api: add getOrElse helper method ([3652819](https://github.com/alelk/pws-android/commit/3652819a316557b942de5067728bb804925c49f3))

# [2.2.0-rc.11](https://github.com/alelk/pws-android/compare/v2.2.0-rc.10...v2.2.0-rc.11) (2025-11-27)


### Features

* **domain:** Reimplement song creation use case ([c73eb32](https://github.com/alelk/pws-android/commit/c73eb32779446e1deaa3c2099fe5e086c8a78f6f))

# [2.2.0-rc.10](https://github.com/alelk/pws-android/compare/v2.2.0-rc.9...v2.2.0-rc.10) (2025-11-26)


### Bug Fixes

* **test:** Add song number link arb ([d20d4d2](https://github.com/alelk/pws-android/commit/d20d4d2769ade11d82ec78374d24b7827c739398))

# [2.2.0-rc.9](https://github.com/alelk/pws-android/compare/v2.2.0-rc.8...v2.2.0-rc.9) (2025-11-26)


### Features

* **domain:** Add song number use cases ([2de61b3](https://github.com/alelk/pws-android/commit/2de61b376ba7a08ad85ab023aa3ed370d017ea7a))

# [2.2.0-rc.8](https://github.com/alelk/pws-android/compare/v2.2.0-rc.7...v2.2.0-rc.8) (2025-11-25)


### Features

* **domain:** Update Song use cases and repositories ([288e2ce](https://github.com/alelk/pws-android/commit/288e2cec36fa593bf4245b36bc3caefb83e6751b))

# [2.2.0-rc.7](https://github.com/alelk/pws-android/compare/v2.2.0-rc.6...v2.2.0-rc.7) (2025-11-25)


### Features

* **domain:** Update OptionalField api: add forEach method ([8db2dd8](https://github.com/alelk/pws-android/commit/8db2dd8f48006880852be02d2ec808f83aa2bc41))

# [2.2.0-rc.6](https://github.com/alelk/pws-android/compare/v2.2.0-rc.5...v2.2.0-rc.6) (2025-11-25)


### Features

* **domain:** Update book repositories and use cases ([023fb36](https://github.com/alelk/pws-android/commit/023fb36b9a690f31f6ab34fe72c9d0393929efdc))

# [2.2.0-rc.5](https://github.com/alelk/pws-android/compare/v2.2.0-rc.4...v2.2.0-rc.5) (2025-11-22)


### Bug Fixes

* fix github packages publication ([1257918](https://github.com/alelk/pws-android/commit/12579183e756884e0028b6a229f131a9cf66f614))

# [2.2.0-rc.4](https://github.com/alelk/pws-android/compare/v2.2.0-rc.3...v2.2.0-rc.4) (2025-11-22)


### Bug Fixes

* **domain:** fix CreateSongCommand ([fe362f4](https://github.com/alelk/pws-android/commit/fe362f4389749d6a5cdebf9ad809598662355ad7))
* fix build issues ([1a808b4](https://github.com/alelk/pws-android/commit/1a808b4991c0b5c9b8e707946bffedc2cf9b3249))


### Features

* **domain:** add book and song use cases ([35e3411](https://github.com/alelk/pws-android/commit/35e3411bb8d16d1b9b4376545e0ebfe603c8d2c0))
* **domain:** add hasChanges() method into UpdateBookCommand model ([bafb5b8](https://github.com/alelk/pws-android/commit/bafb5b86776662de17350e900e0151397e0ba404))
* **domain:** add interfaces: Song repositories ([c509dfb](https://github.com/alelk/pws-android/commit/c509dfb4b4d568f2287245901d96f34634e19305))
* **domain:** add song use cases ([21e4daf](https://github.com/alelk/pws-android/commit/21e4daf2815e746be63bcf748ec4c9dda4be6bfb))
* **domain:** book repository interfaces refactoring ([42f1e57](https://github.com/alelk/pws-android/commit/42f1e574cb257ba9fd9f95b561cebabbbf39e157))

# [2.2.0-rc.3](https://github.com/alelk/pws-android/compare/v2.2.0-rc.2...v2.2.0-rc.3) (2025-11-17)


### Features

* **domain, database:** domain refactoring; database module refactoring ([#82](https://github.com/alelk/pws-android/issues/82)) ([842da76](https://github.com/alelk/pws-android/commit/842da769a158886e40590e9d95f57e7b10cfab93))
* **domain:** make some domain types comparable ([7f296c5](https://github.com/alelk/pws-android/commit/7f296c5bea4f85f8f502e1a066f36d0fc230c59d))
* **repository:** implement book and bookstatistic repositories ([#83](https://github.com/alelk/pws-android/issues/83)) ([fa21ae6](https://github.com/alelk/pws-android/commit/fa21ae6f1eb3057d3f90804a690cfe4fac1dbecc))

# [2.2.0-rc.3](https://github.com/alelk/pws-android/compare/v2.2.0-rc.2...v2.2.0-rc.3) (2025-11-06)


### Features

* **domain, database:** domain refactoring; database module refactoring ([#82](https://github.com/alelk/pws-android/issues/82)) ([842da76](https://github.com/alelk/pws-android/commit/842da769a158886e40590e9d95f57e7b10cfab93))
* **repository:** implement book and bookstatistic repositories ([#83](https://github.com/alelk/pws-android/issues/83)) ([fa21ae6](https://github.com/alelk/pws-android/commit/fa21ae6f1eb3057d3f90804a690cfe4fac1dbecc))

# [2.2.0-rc.3](https://github.com/alelk/pws-android/compare/v2.2.0-rc.2...v2.2.0-rc.3) (2025-11-05)


### Features

* **domain, database:** domain refactoring; database module refactoring ([#82](https://github.com/alelk/pws-android/issues/82)) ([842da76](https://github.com/alelk/pws-android/commit/842da769a158886e40590e9d95f57e7b10cfab93))

# [2.2.0-rc.2](https://github.com/alelk/pws-android/compare/v2.2.0-rc.1...v2.2.0-rc.2) (2025-10-29)


### Bug Fixes

* **database:** fix database issue: when tag is updated, all tag's song references deleting ([6237db2](https://github.com/alelk/pws-android/commit/6237db2e12a9da22f4e5b73aa14eb262e4cdd23b))

# [2.2.0-rc.1](https://github.com/alelk/pws-android/compare/v2.1.1-rc.5...v2.2.0-rc.1) (2025-10-29)


### Features

* **database:** implement database migrator for pws db v2.0.0 ([0df77c4](https://github.com/alelk/pws-android/commit/0df77c4c3c063444f3eb20982d7a639c983c4519))

## [2.1.1-rc.5](https://github.com/alelk/pws-android/compare/v2.1.1-rc.4...v2.1.1-rc.5) (2025-10-09)


### Bug Fixes

* **project:** app module packages refactoring ([31fafba](https://github.com/alelk/pws-android/commit/31fafba013580671443a6355a535c0dcceeecd30))

## [2.1.1-rc.4](https://github.com/alelk/pws-android/compare/v2.1.1-rc.3...v2.1.1-rc.4) (2025-10-02)


### Bug Fixes

* **project:** update dependencies ([#78](https://github.com/alelk/pws-android/issues/78)) ([7e5a911](https://github.com/alelk/pws-android/commit/7e5a911875c9ba76fb0b422e6e83f16d10ed6fc4))

## [2.1.1-rc.3](https://github.com/alelk/pws-android/compare/v2.1.1-rc.2...v2.1.1-rc.3) (2025-10-01)


### Bug Fixes

* **backup:** fix backups ([44045ad](https://github.com/alelk/pws-android/commit/44045ad92f7ee70ae0165c57a7f4ef01c9c84bcd))
* **database:** fix database native build ([aa5feef](https://github.com/alelk/pws-android/commit/aa5feef5b6122076232a1970ea225770753d116a))

## [2.1.1-rc.2](https://github.com/alelk/pws-android/compare/v2.1.1-rc.1...v2.1.1-rc.2) (2025-03-18)


### Bug Fixes

* **database:** fix database native build ([f0adc89](https://github.com/alelk/pws-android/commit/f0adc89d9705c4d9f9a5dd81b3de76f6bbae43e5))

## [2.1.1-rc.1](https://github.com/alelk/pws-android/compare/v2.1.0...v2.1.1-rc.1) (2025-03-07)


### Bug Fixes

* **backup:** fix backups ([f0291d8](https://github.com/alelk/pws-android/commit/f0291d8413948a5122678b8e97967c2b8bebb43d))

# [2.1.0](https://github.com/alelk/pws-android/compare/v2.0.3...v2.1.0) (2025-03-06)


### Bug Fixes

* **build:** update library dependencies ([2f364d3](https://github.com/alelk/pws-android/commit/2f364d3ea80351376a33f1d69f2d4b270b1597a5))
* **build:** update library dependencies ([#76](https://github.com/alelk/pws-android/issues/76)) ([27c6e7f](https://github.com/alelk/pws-android/commit/27c6e7ff5e80916671c1d7fa5b87e6211344c74b))


### Features

* **app:** add link to rustore download for 'ru' flavor ([0dbed7d](https://github.com/alelk/pws-android/commit/0dbed7d053f0da6dc544e9bae132a5623b0b698a))

# [2.1.0-rc.1](https://github.com/alelk/pws-android/compare/v2.0.4-rc.2...v2.1.0-rc.1) (2025-03-06)


### Features

* **app:** add link to rustore download for 'ru' flavor ([0dbed7d](https://github.com/alelk/pws-android/commit/0dbed7d053f0da6dc544e9bae132a5623b0b698a))

## [2.0.4-rc.2](https://github.com/alelk/pws-android/compare/v2.0.4-rc.1...v2.0.4-rc.2) (2025-03-05)


### Bug Fixes

* **build:** update library dependencies ([2f364d3](https://github.com/alelk/pws-android/commit/2f364d3ea80351376a33f1d69f2d4b270b1597a5))

## [2.0.4-rc.1](https://github.com/alelk/pws-android/compare/v2.0.3...v2.0.4-rc.1) (2025-03-03)


### Bug Fixes

* **build:** update library dependencies ([#76](https://github.com/alelk/pws-android/issues/76)) ([27c6e7f](https://github.com/alelk/pws-android/commit/27c6e7ff5e80916671c1d7fa5b87e6211344c74b))

## [2.0.3](https://github.com/alelk/pws-android/compare/v2.0.2...v2.0.3) (2025-03-03)


### Bug Fixes

* **build:** add target iosSimulatorArm64 ([96e3482](https://github.com/alelk/pws-android/commit/96e34822d06cdfc5e58e73c5d4d18fc62f354a02))
* **build:** add target iosX64 ([5bdb7db](https://github.com/alelk/pws-android/commit/5bdb7dbf4aa7d28d6a6a4d73f4eca30e09e4c2e3))
* **build:** enable cross platform ios compilation ([37d7134](https://github.com/alelk/pws-android/commit/37d7134e733e039bbf78c0f6deba8d9e3d1d7d16))
* **project:** update project dependencies ([2c79623](https://github.com/alelk/pws-android/commit/2c79623f36f0ab4a4111e7d52e8d993851ee24c7))

## [2.0.3-rc.4](https://github.com/alelk/pws-android/compare/v2.0.3-rc.3...v2.0.3-rc.4) (2025-03-03)


### Bug Fixes

* **project:** update project dependencies ([2c79623](https://github.com/alelk/pws-android/commit/2c79623f36f0ab4a4111e7d52e8d993851ee24c7))

## [2.0.3-rc.3](https://github.com/alelk/pws-android/compare/v2.0.3-rc.2...v2.0.3-rc.3) (2025-03-03)


### Bug Fixes

* **build:** add target iosX64 ([5bdb7db](https://github.com/alelk/pws-android/commit/5bdb7dbf4aa7d28d6a6a4d73f4eca30e09e4c2e3))

## [2.0.3-rc.2](https://github.com/alelk/pws-android/compare/v2.0.3-rc.1...v2.0.3-rc.2) (2025-03-03)


### Bug Fixes

* **build:** add target iosSimulatorArm64 ([96e3482](https://github.com/alelk/pws-android/commit/96e34822d06cdfc5e58e73c5d4d18fc62f354a02))

## [2.0.3-rc.1](https://github.com/alelk/pws-android/compare/v2.0.2...v2.0.3-rc.1) (2025-03-03)


### Bug Fixes

* **build:** enable cross platform ios compilation ([37d7134](https://github.com/alelk/pws-android/commit/37d7134e733e039bbf78c0f6deba8d9e3d1d7d16))

## [2.0.2](https://github.com/alelk/pws-android/compare/v2.0.1...v2.0.2) (2025-03-02)


### Bug Fixes

* **app:** fix books fragment issue: display book short name ([30bc993](https://github.com/alelk/pws-android/commit/30bc9937b8842f556f30db940a086db8ea874fea))
* **database:** rebuild database 2.0.0 files ([d2b9758](https://github.com/alelk/pws-android/commit/d2b9758f84efe98237adb7e28124a3d15bcf4447))

## [2.0.1](https://github.com/alelk/pws-android/compare/v2.0.0...v2.0.1) (2025-03-01)


### Bug Fixes

* **search:** fix song search issue: search by song name; search from song activity ([#73](https://github.com/alelk/pws-android/issues/73)) ([8ea0ae5](https://github.com/alelk/pws-android/commit/8ea0ae5cfa6efd95de27494e9f850c07678390ae))

# [2.0.0](https://github.com/alelk/pws-android/compare/v1.15.0...v2.0.0) (2025-03-01)


* feat!: new pre-release ([13a6f2f](https://github.com/alelk/pws-android/commit/13a6f2f57c8e3aeee925913267a3dcaa16dec64b))


### Bug Fixes

* **app:** reimplement history view model ([2e2e2a3](https://github.com/alelk/pws-android/commit/2e2e2a350c969977af3c25b53d1fe0ae891b6dd7))
* **ci:** fix publish script ([f82807b](https://github.com/alelk/pws-android/commit/f82807b9a26c86d8effc184c90347a52b496ac87))
* **database:** add database-test-fixtures module ([c61f9b8](https://github.com/alelk/pws-android/commit/c61f9b8145beb820ddbee11f5305a7270e4c8c0d))
* **database:** add pws debug-ru database v2.0.0 ([ed6e9f7](https://github.com/alelk/pws-android/commit/ed6e9f7b111a14824b1175e912ff5d01191dfb3b))
* **database:** fix song suggestions providing issue ([3b6f1cd](https://github.com/alelk/pws-android/commit/3b6f1cde29974c247465b24790ff720813e6cfe4))
* **database:** mark room-ktx dependency as runtime-only ([3158642](https://github.com/alelk/pws-android/commit/31586428b424171603d75b0b94636a05f433aee5))
* **database:** remove room ktx dependency from jvmMain ([521e8a8](https://github.com/alelk/pws-android/commit/521e8a87c989847ac363ccfb27844e8afcf70a95))
* **database:** update song-references dao: use domain song id type in all method signatures ([24ab03c](https://github.com/alelk/pws-android/commit/24ab03c0c2c9c371c6090dea369bb55142aaa065))
* **project:** update gradle version & kotlin version ([ead7018](https://github.com/alelk/pws-android/commit/ead70182dcb8ddbfbefa84ba2fcc4c2b76accbb8))


### Features

* **database:** implement pws 1x migration data provider ([eae4eff](https://github.com/alelk/pws-android/commit/eae4eff8cde3de549d345d9971774cd279a26321))
* **database:** implement user data migration from previous database v1x ([9e71939](https://github.com/alelk/pws-android/commit/9e719399dca634364449c23fa74a1b9f6a510440))
* **database:** pws db 1x data provider: fetch tags ([5aefd59](https://github.com/alelk/pws-android/commit/5aefd595185918b3115bb5f69f8a31f99cb35260))
* **database:** update song-references dao: get references by song id ([3851bd9](https://github.com/alelk/pws-android/commit/3851bd96fd059e686666e83baa8cf307e4d1ecf9))
* **database:** update song-references dao: get references by song id and ref song number ([b8b1b63](https://github.com/alelk/pws-android/commit/b8b1b6367181b172e8480f4cf1f5df7520e8bb29))
* **publication:** configure multiplatform github packages publishing ([8969470](https://github.com/alelk/pws-android/commit/8969470af9d68723016c5773788af2ea2fdf7141))
* **publication:** configure multiplatform github packages publishing ([#69](https://github.com/alelk/pws-android/issues/69)) ([8c2507c](https://github.com/alelk/pws-android/commit/8c2507cbae881be43390a5e5030b7e479c08fa3d))
* **serialization:** implement domain model serialization ([#68](https://github.com/alelk/pws-android/issues/68)) ([31bb52b](https://github.com/alelk/pws-android/commit/31bb52b615ac0fd9ab303afb61d164a22bcce626))


### BREAKING CHANGES

* database schema has changed

# [2.0.0-rc.15](https://github.com/alelk/pws-android/compare/v2.0.0-rc.14...v2.0.0-rc.15) (2025-03-01)


### Bug Fixes

* **database:** add pws debug-ru database v2.0.0 ([ed6e9f7](https://github.com/alelk/pws-android/commit/ed6e9f7b111a14824b1175e912ff5d01191dfb3b))

# [2.0.0-rc.14](https://github.com/alelk/pws-android/compare/v2.0.0-rc.13...v2.0.0-rc.14) (2025-03-01)


### Features

* **database:** implement pws 1x migration data provider ([eae4eff](https://github.com/alelk/pws-android/commit/eae4eff8cde3de549d345d9971774cd279a26321))
* **database:** implement user data migration from previous database v1x ([9e71939](https://github.com/alelk/pws-android/commit/9e719399dca634364449c23fa74a1b9f6a510440))
* **database:** pws db 1x data provider: fetch tags ([5aefd59](https://github.com/alelk/pws-android/commit/5aefd595185918b3115bb5f69f8a31f99cb35260))

# [2.0.0-rc.13](https://github.com/alelk/pws-android/compare/v2.0.0-rc.12...v2.0.0-rc.13) (2025-02-24)


### Bug Fixes

* **app:** reimplement history view model ([2e2e2a3](https://github.com/alelk/pws-android/commit/2e2e2a350c969977af3c25b53d1fe0ae891b6dd7))

# [2.0.0-rc.12](https://github.com/alelk/pws-android/compare/v2.0.0-rc.11...v2.0.0-rc.12) (2025-02-24)


### Bug Fixes

* **database:** fix song suggestions providing issue ([3b6f1cd](https://github.com/alelk/pws-android/commit/3b6f1cde29974c247465b24790ff720813e6cfe4))

# [2.0.0-rc.11](https://github.com/alelk/pws-android/compare/v2.0.0-rc.10...v2.0.0-rc.11) (2025-02-24)


### Bug Fixes

* **database:** update song-references dao: use domain song id type in all method signatures ([24ab03c](https://github.com/alelk/pws-android/commit/24ab03c0c2c9c371c6090dea369bb55142aaa065))

# [2.0.0-rc.10](https://github.com/alelk/pws-android/compare/v2.0.0-rc.9...v2.0.0-rc.10) (2025-02-24)


### Features

* **database:** update song-references dao: get references by song id and ref song number ([b8b1b63](https://github.com/alelk/pws-android/commit/b8b1b6367181b172e8480f4cf1f5df7520e8bb29))

# [2.0.0-rc.9](https://github.com/alelk/pws-android/compare/v2.0.0-rc.8...v2.0.0-rc.9) (2025-02-24)


### Features

* **database:** update song-references dao: get references by song id ([3851bd9](https://github.com/alelk/pws-android/commit/3851bd96fd059e686666e83baa8cf307e4d1ecf9))

# [2.0.0-rc.8](https://github.com/alelk/pws-android/compare/v2.0.0-rc.7...v2.0.0-rc.8) (2025-02-24)


### Bug Fixes

* **database:** remove room ktx dependency from jvmMain ([521e8a8](https://github.com/alelk/pws-android/commit/521e8a87c989847ac363ccfb27844e8afcf70a95))

# [2.0.0-rc.7](https://github.com/alelk/pws-android/compare/v2.0.0-rc.6...v2.0.0-rc.7) (2025-02-24)


### Bug Fixes

* **database:** add database-test-fixtures module ([c61f9b8](https://github.com/alelk/pws-android/commit/c61f9b8145beb820ddbee11f5305a7270e4c8c0d))

# [2.0.0-rc.6](https://github.com/alelk/pws-android/compare/v2.0.0-rc.5...v2.0.0-rc.6) (2025-02-21)


### Bug Fixes

* **project:** update gradle version & kotlin version ([ead7018](https://github.com/alelk/pws-android/commit/ead70182dcb8ddbfbefa84ba2fcc4c2b76accbb8))

# [2.0.0-rc.5](https://github.com/alelk/pws-android/compare/v2.0.0-rc.4...v2.0.0-rc.5) (2025-02-20)


### Bug Fixes

* **database:** mark room-ktx dependency as runtime-only ([3158642](https://github.com/alelk/pws-android/commit/31586428b424171603d75b0b94636a05f433aee5))


### Features

* **publication:** configure multiplatform github packages publishing ([8969470](https://github.com/alelk/pws-android/commit/8969470af9d68723016c5773788af2ea2fdf7141))

# [2.0.0-rc.4](https://github.com/alelk/pws-android/compare/v2.0.0-rc.3...v2.0.0-rc.4) (2025-02-20)


### Features

* **publication:** configure multiplatform github packages publishing ([#69](https://github.com/alelk/pws-android/issues/69)) ([8c2507c](https://github.com/alelk/pws-android/commit/8c2507cbae881be43390a5e5030b7e479c08fa3d))

# [2.0.0-rc.3](https://github.com/alelk/pws-android/compare/v2.0.0-rc.2...v2.0.0-rc.3) (2025-02-18)


### Features

* **serialization:** implement domain model serialization ([#68](https://github.com/alelk/pws-android/issues/68)) ([31bb52b](https://github.com/alelk/pws-android/commit/31bb52b615ac0fd9ab303afb61d164a22bcce626))

# [2.0.0-rc.2](https://github.com/alelk/pws-android/compare/v2.0.0-rc.1...v2.0.0-rc.2) (2025-02-16)


### Bug Fixes

* **ci:** fix publish script ([f82807b](https://github.com/alelk/pws-android/commit/f82807b9a26c86d8effc184c90347a52b496ac87))

# [2.0.0-rc.1](https://github.com/alelk/pws-android/compare/v1.15.0...v2.0.0-rc.1) (2025-02-16)


* feat!: new pre-release ([13a6f2f](https://github.com/alelk/pws-android/commit/13a6f2f57c8e3aeee925913267a3dcaa16dec64b))


### BREAKING CHANGES

* database schema has changed

# [1.15.0](https://github.com/alelk/pws-android/compare/v1.14.0...v1.15.0) (2025-02-16)


### Features

* **release:** update app version: v32 ([0d4122e](https://github.com/alelk/pws-android/commit/0d4122efc5eed036f17ee21cdacb06c0a9ef7d49))

# [1.14.0](https://github.com/alelk/pws-android/compare/v1.13.0...v1.14.0) (2025-02-13)


### Features

* **dependency-injection:** Add Hilt dependency injection to SongPreferencesDialogFragment ([#65](https://github.com/alelk/pws-android/issues/65)) ([abc039d](https://github.com/alelk/pws-android/commit/abc039dc8cd75af98845a082107ae6020533e38f))

# [1.13.0](https://github.com/alelk/pws-android/compare/v1.12.0...v1.13.0) (2025-02-12)


### Features

* **category:** Add sorting functionality for tag songs list ([#64](https://github.com/alelk/pws-android/issues/64)) ([1629a04](https://github.com/alelk/pws-android/commit/1629a0478ea072119e200f6574510502ce14df2e))

# [1.12.0](https://github.com/alelk/pws-android/compare/v1.11.4...v1.12.0) (2025-02-11)


### Features

* **favorites:** Add sorting direction and menu icons for favorites list ([#63](https://github.com/alelk/pws-android/issues/63)) ([5e0686c](https://github.com/alelk/pws-android/commit/5e0686cbb8e2aacef3ed719b78c2e83151d0df1c))

## [1.11.4](https://github.com/alelk/pws-android/compare/v1.11.3...v1.11.4) (2025-02-04)


### Bug Fixes

* update library versions ([#56](https://github.com/alelk/pws-android/issues/56)) ([be27b34](https://github.com/alelk/pws-android/commit/be27b346e012da75f5bc714fa3b87075a2bcf145))

## [1.11.3](https://github.com/alelk/pws-android/compare/v1.11.2...v1.11.3) (2025-02-03)


### Bug Fixes

* **search:** fix case-insensitive search ([#55](https://github.com/alelk/pws-android/issues/55)) ([6498749](https://github.com/alelk/pws-android/commit/64987498e68310addc16340a2f03e30f47404628))

## [1.11.2](https://github.com/alelk/pws-android/compare/v1.11.1...v1.11.2) (2025-01-02)


### Bug Fixes

* configure domain package publication ([#50](https://github.com/alelk/pws-android/issues/50)) ([8e0af70](https://github.com/alelk/pws-android/commit/8e0af70cc35d399bbc8ec549b34c150fc73f5d65))

## [1.11.1](https://github.com/alelk/pws-android/compare/v1.11.0...v1.11.1) (2025-01-01)


### Bug Fixes

* add build script; prepare for new public release ([#49](https://github.com/alelk/pws-android/issues/49)) ([157ebd3](https://github.com/alelk/pws-android/commit/157ebd32ff2a0ee2231dcf439d4c15c9eb7e7e31))

# [1.11.0](https://github.com/alelk/pws-android/compare/v1.10.7...v1.11.0) (2025-01-01)


### Features

* **backup:** backup feature refactoring ([#48](https://github.com/alelk/pws-android/issues/48)) ([e544c4d](https://github.com/alelk/pws-android/commit/e544c4db874bb349569cc80ec4dca89f131a982a))

## [1.10.7](https://github.com/alelk/pws-android/compare/v1.10.6...v1.10.7) (2024-12-30)


### Bug Fixes

* **database:** fix app starting with empty database ([#45](https://github.com/alelk/pws-android/issues/45)) ([02c1d70](https://github.com/alelk/pws-android/commit/02c1d706ee744ee11f92f70fefcb1c48fe994daf))

## [1.10.6](https://github.com/alelk/pws-android/compare/v1.10.5...v1.10.6) (2024-12-30)


### Bug Fixes

* **database:** configure database migration for import/export feature ([#41](https://github.com/alelk/pws-android/issues/41)) ([fe183b2](https://github.com/alelk/pws-android/commit/fe183b20935993a543cc0db42068654e07948596))

## [1.10.5](https://github.com/alelk/pws-android/compare/v1.10.4...v1.10.5) (2024-12-18)


### Bug Fixes

* **share:** fix issue: copying wrong song from context menu ([#43](https://github.com/alelk/pws-android/issues/43)) ([af1114b](https://github.com/alelk/pws-android/commit/af1114b84bde242b7bb8cd26bf40f31a9b7afb2b))

## [1.10.4](https://github.com/alelk/pws-android/compare/v1.10.3...v1.10.4) (2024-10-18)


### Bug Fixes

* **database:** optimize build scripts ([de2694a](https://github.com/alelk/pws-android/commit/de2694a38ff7da9446912b691e087a0159c19357))

## [1.10.3](https://github.com/alelk/pws-android/compare/v1.10.2...v1.10.3) (2024-10-18)


### Bug Fixes

* **database:** database refactoring: remove redundant dao methods ([7a078ad](https://github.com/alelk/pws-android/commit/7a078ade9ffa7a62715653fa461d587c5d30c31e))

## [1.10.2](https://github.com/alelk/pws-android/compare/v1.10.1...v1.10.2) (2024-10-18)


### Bug Fixes

* **publishing:** fix maven publishing (include jvmJar artifact) ([d509d85](https://github.com/alelk/pws-android/commit/d509d858a7c540de140255706e06ace1e7a511f8))

## [1.10.1](https://github.com/alelk/pws-android/compare/v1.10.0...v1.10.1) (2024-10-18)


### Bug Fixes

* **publishing:** fix maven publishing ([f6c2885](https://github.com/alelk/pws-android/commit/f6c28852d3aa80781b803a6c4c761f190f55eadc))

# [1.10.0](https://github.com/alelk/pws-android/compare/v1.9.1...v1.10.0) (2024-10-18)


### Features

* **database:** implement jvm database ([48c073c](https://github.com/alelk/pws-android/commit/48c073c737c4b5e6fe389611bcb94d0f7952f4ff))

## [1.9.1](https://github.com/alelk/pws-android/compare/v1.9.0...v1.9.1) (2024-10-17)


### Bug Fixes

* **publish:** configure release publishing ([29ddea2](https://github.com/alelk/pws-android/commit/29ddea2b93f71c95c17dba09f052fc6eb99dd177))

# [1.9.0](https://github.com/alelk/pws-android/compare/v1.8.0...v1.9.0) (2024-10-17)


### Features

* **app:** reimplement books fragment using room dao ([4346070](https://github.com/alelk/pws-android/commit/4346070fe6e34985b59cae36b02fd9157aec8740))
* **app:** reimplement history and favorites fragment using room dao ([71ea5c2](https://github.com/alelk/pws-android/commit/71ea5c2ee01a640d7ece16c57eaecb5bfe025f74))
* **database:** implement room entities and daos ([a19c6c1](https://github.com/alelk/pws-android/commit/a19c6c1d4faf7d48bab22320cafa58ffbe5d6896))
