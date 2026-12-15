# Third-Party Notices — AuctionHouse Optimazed

The custom `LicenseRef-AuctionHouse-ARR` in the root `LICENSE` applies only to
Project Materials owned by the AuctionHouse Optimazed copyright holder. It
must not be read as relicensing third-party libraries.

## Libraries bundled in the shaded plugin JAR

| Component | Version declared/resolved | License | Notes |
|---|---:|---|---|
| HikariCP | 6.2.1 | Apache-2.0 | JDBC connection pool |
| SQLite JDBC | 3.49.1.0 | Apache-2.0 | Includes native SQLite components; see upstream notices |
| Gson | 2.11.0 | Apache-2.0 | JSON serialization |
| Jedis | 5.2.0 | MIT | Redis client |
| Apache Commons Pool 2 | 2.12.0 (Jedis transitive dependency) | Apache-2.0 | Connection/object pooling |
| SLF4J API | Transitive | MIT | Logging API; use the resolved version in the Gradle dependency report |
| org.json | 20240303 (Jedis transitive dependency) | Public Domain | JSON-java library |

Copies of the applicable Apache-2.0, MIT, and related notices are in
`THIRD-PARTY-LICENSES/`. These notices are informational and do not replace
any upstream license terms. Review the final resolved Gradle dependency graph
when dependencies are updated so new transitive components are added here.

## Runtime library resolved separately by Paper (not bundled in this JAR)

| Component | Version | License | Purpose |
|---|---:|---|---|
| MariaDB Connector/J | 3.5.2 | LGPL-2.1-or-later | Runtime JDBC driver for both MySQL and MariaDB servers |

Paper downloads this dependency from Maven Central using the `libraries` entry
in `src/main/resources/plugin.yml`. Its license is separate from the Project
Materials license. The LGPL-2.1 text is included in `THIRD-PARTY-LICENSES/` for
reference; the driver itself is not copied into the AuctionHouse JAR.

## Components deliberately not bundled

MySQL Connector/J 9.2.0 has been removed from the shaded JAR. Its Community
edition is GPLv2 with the Universal FOSS Exception; the exception is directed
at interoperability with qualifying FOSS software, so it is not being treated
as covered by this project's proprietary ARR terms. See Oracle's licensing
information before independently redistributing or adding that connector:

- https://central.sonatype.com/artifact/com.mysql/mysql-connector-j/9.2.0
- https://oss.oracle.com/licenses/universal-foss-exception/

MariaDB Connector/J is used as the separate runtime connector instead. The
MariaDB documentation states that it supports connections to both MariaDB and
MySQL servers.

## Upstream license references

- HikariCP: https://github.com/brettwooldridge/HikariCP
- SQLite JDBC: https://github.com/xerial/sqlite-jdbc
- Gson: https://github.com/google/gson
- Jedis: https://github.com/redis/jedis
- Apache Commons Pool: https://commons.apache.org/proper/commons-pool/
- SLF4J: https://www.slf4j.org/license.html
- org.json: https://github.com/stleary/JSON-java
- MariaDB Connector/J: https://github.com/mariadb-corporation/mariadb-connector-j
