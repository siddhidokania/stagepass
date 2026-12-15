# StagePass load tests

`concurrency_test.js` spawns 200 virtual users that all try to hold and book the same 10 seats at the same moment.
See the root README for full instructions.

```bash
# k6 installed locally
k6 run load-tests/concurrency_test.js

# or via Docker (Linux: --network host; macOS/Windows: use BASE_URL=http://host.docker.internal:8080)
docker run --rm -i --network host grafana/k6 run - < load-tests/concurrency_test.js
```

Environment variables: `BASE_URL` (default `http://localhost:8080`), `VUS` (default 200), `SEATS` (default 10),
`EVENT_ID` (optional; defaults to the first event with 10 free seats).
