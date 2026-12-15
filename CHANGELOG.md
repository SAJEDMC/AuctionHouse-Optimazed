# Changelog

## 1.0.0

- Initial public release preparation.
- Adds configurable auction listings, search, sorting, and GUI menus.
- Includes transaction-safety safeguards and item recovery workflows.
- Adds multiple economy integrations and optional Vault support.
- Includes SQLite, MySQL, and MariaDB storage modes.
- Adds Redis synchronization and optional integrations.
- Licensing and packaging metadata prepared for a custom All Rights Reserved license.

### Packaging note for the ARR release

MySQL Connector/J is no longer bundled. Paper resolves MariaDB Connector/J 3.5.2 as a separate runtime library; the connector supports both MySQL and MariaDB servers and remains under its own LGPL license.
