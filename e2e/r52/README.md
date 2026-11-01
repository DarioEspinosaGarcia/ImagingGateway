# R5.2 – Distributed XC-WADO / RAD-1XY regression tests

**Runtime:** laptop Docker Desktop, joined to the already-existing `imaging-gateway-control-net`.
**Target:** live IIG on laptop -> IRG and IDS on desktop, with direct public IDC -> IDS download.
**Scope:** nonclinical test data only. This test runner sends real requests and issues real grants.

## Prerequisites

- IIG container `initiating-gateway` running on laptop and connected to the external control network.
- IRG and DICOM Proxy/AuthorizationService running on desktop.
- Public download hostname resolvable and reachable **from the runner container**.
- Separate external configuration at `C:\deploy\ImagingGateway\r52-config.json` with PEM client cert/key and trust CA paths under `/certs`. No PEM files or secrets are stored in Git.
- `C:\deploy\ImagingGateway\host.env` with `CERTS_ROOT` and `GATEWAY_CONTROL_NETWORK` already used by the laptop IIG.
- A passphrase for the encrypted IDC PEM private key must be provided through the separate **read-only file** `R52_IDC_KEY_PASSWORD_HOST_FILE`, stored outside Git and outside `C:\ImagingGateway`. The test-runner never prompts for the passphrase; missing secret fails fast.
- `idc_client_cert_pem`/`idc_client_key_pem` must contain the **authorized IDC identity** used in Postman. A P12/PFX cannot be supplied directly to `SSLContext.load_cert_chain`: obtain authorized PEM files externally. These files must stay outside Git.
- `iig_base_url` must match the IIG certificate SAN; `download_origin` must match the authorized public download domain. Never set `verify=False`.

### Setup on laptop (PowerShell)

From the `ImagingGateway` repository root, copy `e2e/r52` files into the matching folder and set up an external config:

```powershell
Copy-Item .\e2e\r52\config.example.json C:\deploy\ImagingGateway\r52-config.json
notepad C:\deploy\ImagingGateway\r52-config.json
```

Adjust the PEM paths and CA paths to **existing** files. Write the IDC key passphrase to `C:\deploy\ImagingGateway\idc-key-passphrase.txt` (UTF-8, no BOM; one line, no quotes) before running, restrict its Windows NTFS ACL to the local account, and delete the file after the run if it is only needed temporarily. **Do not put the secret into JSON, Git, host.env or shell arguments.** They are paths **inside the runner container**; because `CERTS_ROOT` is mounted as `/certs`, a file in `C:\certs\idc\client.crt` appears as `/certs/idc/client.crt`. Public endpoint might use a public CA; set `download_ca_pem` to `null` to use trusted default public roots.

### Validate and build

```powershell
cd C:\ImagingGateway
$hostEnv = 'C:\deploy\ImagingGateway\host.env'
$env:R52_CONFIG_FILE = 'C:/deploy/ImagingGateway/r52-config.json'
$env:R52_IDC_KEY_PASSWORD_HOST_FILE = 'C:/deploy/ImagingGateway/idc-key-passphrase.txt'
if (-not (Test-Path $env:R52_IDC_KEY_PASSWORD_HOST_FILE -PathType Leaf)) { throw 'Missing IDC key secret file' }
$compose = '.\e2e\r52\compose.yml'

docker compose --env-file $hostEnv -f $compose config --quiet
docker compose --env-file $hostEnv -f $compose build test-runner
```

### Run smoke tests (no expiration wait)

```powershell
docker compose --env-file $hostEnv -f $compose run --rm test-runner `
  python -m pytest -v -p no:cacheprovider -m smoke test_xcwado_e2e.py
```

### Run all tests including expiration

```powershell
docker compose --env-file $hostEnv -f $compose run --rm test-runner
```

Do not launch in parallel. Each test issues a new grant; the tests are sequential and are intentionally not optimized as load tests. The suite never follows redirects automatically and validates the redirect origin before presenting the IDC certificate/grant to it.

### Cleanup

```powershell
docker compose --env-file $hostEnv -f $compose down --remove-orphans
```

Do not use `down -v`; do not alter `authorization-state-store` or other stacks.

## Important limitations

- Results depend on the physical lab, certificate provisioning, name resolution, and available DICOM study. They are **not** proof of cross-border PKI governance or ATNA conformance.
- No unauthorized IDC certificate or absent-client-cert mTLS handshake tests are included yet; these belong to R5.3.
- `httpx` is configured to ignore proxy environment variables (`trust_env=False`). If the public hostname needs explicit split DNS, configure that in the Docker runtime or host infrastructure rather than bypassing TLS verification.
- No raw DICOM bytes or grant values are logged or saved. Failure diagnostics intentionally omit request headers and secret references.
- Avoid testing with clinical data, and do not commit `r52-config.json`, certificate material, or local test outputs.
