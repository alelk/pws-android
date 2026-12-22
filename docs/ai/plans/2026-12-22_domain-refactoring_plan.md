---
status: stable
owner: Alex
updated: 2026-12-22
related: [ ../../../../pws-core/docs/ai/plans/2026-12-22_domain-refactoring/README.md ]
---

# Указатель: план рефакторинга домена (2026-12-22)

План живёт в `pws-core` (домен там), но затрагивает и этот репозиторий:

- **План:** [`../pws-core/docs/ai/plans/2026-12-22_domain-refactoring/README.md`](../../../../pws-core/docs/ai/plans/2026-12-22_domain-refactoring/README.md)
- **Ревью-основание:** [`../pws-core/docs/ai/reviews/2026-12-22_domain-review.md`](../../../../pws-core/docs/ai/reviews/2026-12-22_domain-review.md)

Что меняется здесь: `:data:content-delivery` (перехват и отмена, `Clock` в установке/обновлении,
`UpdateInstalledBookUseCase`, перевод на `DomainError`), `:app-compose` (перехват и отмена в платформенных
действиях; слушатель Auto Backup после коммита регистрируется в pws-core `:data:repo-room` androidMain DI), `:data:db-android` (тест вложенных транзакций в режиме
совместимости SQLCipher — Robolectric, прогон на Mac). Ветка — `feature/domain-refactoring`.
