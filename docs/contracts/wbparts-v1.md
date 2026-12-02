# WBParts HTML contract v1

The application issues HTTPS GET `https://www.wbparts.com/search.cfm?q=<encoded query>`. Only `wbparts.com` and `www.wbparts.com`, port 443, without user information are accepted. Redirects must satisfy the same policy. Connect timeout is 10 seconds, read/write 15 seconds and total call 20 seconds.

The response is HTML, not JSON. Search results use a table with a `Part Number` header and optional NSN/description cells. A selected part may link to a detail page under the same approved hosts. Detail parsing recognizes `Product Details`, part alternates and NSN formatted `NNNN-NN-NNN-NNNN`. Missing optional fields remain null. An unavailable detail page preserves usable search results; unavailable search, non-success HTTP, empty/incomplete HTML return no result. Coroutine cancellation propagates to the screen owner.

Synthetic fixtures in `app/src/test/resources/wbparts/v1/` define the parser regression contract without scraping production data. `WbPartsContractTest` covers search/detail, unapproved origin, empty/incomplete response, HTTP 503, timeout and cancellation. `WbPartsUrlPolicyTest` covers URL restrictions. A future upstream HTML change requires a new fixture and reviewed parser change. This document does not claim WBParts guarantees an API SLA.

Room databases remain separate: `blackhawk.db` schema 12 serves the active En Ruta data; `preflight.db` schema 2 serves Preflight. Both retain explicit migrations and owner isolation. Recovery is documented in `docs/room-v5.6.0-recovery.md`. No database consolidation is part of 5.9/5.10.
