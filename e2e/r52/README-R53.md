# R5.3 — Negative mTLS, PKI, and IDC certificate-binding regression

**Runtime:** laptop Docker Desktop. **Targets:** unchanged IIG on laptop, unchanged public IDS on desktop. **Test data:** synthetic DICOM series only. **Run from:** `C:\ImagingGateway`.

## Behavioral contract (verified against the project's configuration)

| ID | Entry point / presented credential | Required result |
| --- | --- | --- |
| R53-01 | IIG, no client certificate | Explicit TLS client-authentication failure |
| R53-02 | IIG, client certificate issued by a newly generated untrusted test CA | Explicit TLS client-authentication failure |
| R53-03 | IIG, **different** IDC certificate signed by an already trusted IDC CA, absent from the IIG SHA-256 allowlist | **HTTP 403** from IIG |
| R53-04 | IDS public, same different IDC certificate and grant originally issued for the authorized IDC | **HTTP 403** `idc_certificate_mismatch`; subsequent download with the original IDC succeeds |

**Critical trust distinction:** IIG uses `client-auth: need` and trusts `idc-root-ca.crt` for client certificates; the authorization filter independently enforces a SHA-256 allowlist. The public IDS uses Traefik `RequireAnyClientCert`, **not** `RequireAndVerifyClientCert`; its application compares the certificate fingerprint against the IDC certificate bound to the grant. Tests R53-02 and R53-03 apply to **IIG**, not the public IDS.

The R53-01/02 negative handshake probes are intentionally restricted to **TLS 1.2**, which is enabled by the IIG. TLS 1.2 reports client-authentication failure during the initial TLS handshake. This does **not** prove identical behavior under TLS 1.3 (a separate planned extension).

The test suite includes a positive control (`307` issued to the authorized IDC) before interpreting any negative TLS outcome. Generic network errors, timeouts, server-identity verification errors or arbitrary HTTP failures do not count as passing a TLS rejection test. No server TLS checks are disabled.

## Files to add to the existing ImagingGateway repository

Copy the package contents preserving the `e2e/r52/` paths. The package **only adds new files**, leaving R5.2 untouched:

- `Dockerfile.r53`
- `compose.r53.yml`
- `requirements-r53.txt`
- `r53-config.example.json`
- `test_xcwado_r53.py`
- `README-R53.md`

The R5.3 runner reuses `test_xcwado_e2e.py`, `pytest.ini`, `requirements.txt` and the existing externally mounted R5.2 configuration and encrypted IDC private key.

## Prerequisite: a second, CA-trusted but NOT authorized IDC certificate

**Do not reuse the authorized IDC cert** and **do not add the alternative to the IIG allowlist**. This must be a separate RSA certificate with `clientAuth` EKU, signed by the CA that the IIG already trusts for IDC client authentication (`idc-root-ca.crt`). Ideally issue a **short-lived** test-only credential from the existing lab CA.

The alternative cert and encrypted key should be located outside Git, for example:

```text
C:\certs\idc\r53-alt\idc-r53-alt.crt
C:\certs\idc\r53-alt\idc-r53-alt.key
```

If no such certificate exists, follow the lab's authorized local CA issuance procedure. The CA **private key must remain outside the test runner and must not be mounted into Docker**. **Important:** the inherited R5.2 runner mounts the entire `CERTS_ROOT` directory read-only. If the CA private key is currently stored anywhere underneath `CERTS_ROOT`, it would be readable by this container; issue the test certificate using a separate secured signing environment, or keep the CA signing key under a protected directory outside `CERTS_ROOT` before deploying the runner. An example using local OpenSSL follows; perform signing only where authorized. Adjust CA paths to actual paths.

```powershell
# Provision the alternate identity outside Git (on the laptop)
$altDir = 'C:\certs\idc\r53-alt'
New-Item -ItemType Directory -Path $altDir -Force | Out-Null

openssl version
# Creates an encrypted 3072-bit RSA private key (prompts for its passphrase)
openssl genpkey -algorithm RSA -aes-256-cbc `
  -pkeyopt rsa_keygen_bits:3072 `
  -out "$altDir\idc-r53-alt.key"
if ($LASTEXITCODE -ne 0) { throw 'Alternative key generation failed' }

openssl req -new -key "$altDir\idc-r53-alt.key" `
  -subj '/CN=R53-Alternative-IDC/O=XCWADO-Test' `
  -out "$altDir\idc-r53-alt.csr"
if ($LASTEXITCODE -ne 0) { throw 'Alternative CSR generation failed' }

@'
basicConstraints=critical,CA:FALSE
keyUsage=critical,digitalSignature
extendedKeyUsage=clientAuth
subjectKeyIdentifier=hash
authorityKeyIdentifier=keyid,issuer
'@ | Set-Content -LiteralPath "$altDir\r53-client.ext" -Encoding ascii

# Signing must be performed locally with the existing authorized IDC CA.
$caCert = 'C:\certs\idc\ca\idc-root-ca.crt'
$caKey = 'C:\secure-pki\idc-root-ca.key'  # signing key must be OUTSIDE CERTS_ROOT
if (-not (Test-Path $caCert -PathType Leaf)) { throw 'IDC root CA certificate missing' }
if (-not (Test-Path $caKey -PathType Leaf)) { throw 'IDC root CA private key missing: use your CA issuance process' }

$serial = '0x' + [guid]::NewGuid().ToString('N')
openssl x509 -req -sha256 -days 2 `
  -in "$altDir\idc-r53-alt.csr" `
  -CA "$caCert" -CAkey "$caKey" `
  -set_serial "$serial" `
  -extfile "$altDir\r53-client.ext" `
  -out "$altDir\idc-r53-alt.crt"
if ($LASTEXITCODE -ne 0) { throw 'Alternative CA signing failed' }

openssl verify -purpose sslclient -CAfile "$caCert" "$altDir\idc-r53-alt.crt"
if ($LASTEXITCODE -ne 0) { throw 'Alternative certificate does not validate to the IDC CA' }
```

Be sure that the CA signing key is not present within the runner-mounted `CERTS_ROOT` at runtime. Restrict the alternative private key's Windows ACL and avoid storing the resulting key, CSR, extension, or secrets in the repository. Remove temporary CSR and extension files after issuance if no longer required.

## External configuration

On the laptop:

```powershell
cd C:\ImagingGateway
Copy-Item .\e2e\r52\r53-config.example.json C:\deploy\ImagingGateway\r53-config.json
```

Edit `C:\deploy\ImagingGateway\r53-config.json` to point to the alternative certificate/key **inside the container's `/certs` mount**. The example values are correct only when the credential files exist at the sample paths. Do not place any passphrase in JSON.

Recreate **two temporary passphrase files** outside Git (the previous R5.2 cleanup deleted the authorized IDC file). The commands below grant `FullControl` to the current Windows account to avoid the earlier `Remove-Item` ACL issue, and retain SYSTEM access. Do not display or paste the passphrases.

```powershell
function Write-LabSecretFile([string]$destination, [string]$prompt) {
    $secure = Read-Host $prompt -AsSecureString
    $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
    try {
        $plain = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)
        [System.IO.File]::WriteAllText(
            $destination, $plain, [System.Text.UTF8Encoding]::new($false)
        )
    }
    finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
        Remove-Variable plain -ErrorAction SilentlyContinue
    }
    $identity = [System.Security.Principal.WindowsIdentity]::GetCurrent().Name
    icacls $destination /inheritance:r | Out-Null
    icacls $destination /grant:r "${identity}:(F)" 'SYSTEM:(F)' | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Unable to restrict secret ACL' }
}

Write-LabSecretFile 'C:\deploy\ImagingGateway\idc-key-passphrase.txt' `
  'Existing authorized IDC PEM passphrase'
Write-LabSecretFile 'C:\deploy\ImagingGateway\r53-alt-key-passphrase.txt' `
  'New alternate IDC PEM passphrase'
```

## Validate, build, and run

On the laptop, using the already running IIG and the existing cross-host LAN deployment:

```powershell
cd C:\ImagingGateway
$hostEnv = 'C:\deploy\ImagingGateway\host.env'
$compose = '.\e2e\r52\compose.r53.yml'
$env:R52_CONFIG_FILE = 'C:/deploy/ImagingGateway/r52-config.json'
$env:R52_IDC_KEY_PASSWORD_HOST_FILE = 'C:/deploy/ImagingGateway/idc-key-passphrase.txt'
$env:R53_CONFIG_FILE = 'C:/deploy/ImagingGateway/r53-config.json'
$env:R53_ALT_KEY_PASSWORD_HOST_FILE = 'C:/deploy/ImagingGateway/r53-alt-key-passphrase.txt'

docker compose --env-file "$hostEnv" -f "$compose" config --quiet
if ($LASTEXITCODE -ne 0) { throw 'R5.3 Compose invalid' }

docker compose --env-file "$hostEnv" -f "$compose" build test-runner
if ($LASTEXITCODE -ne 0) { throw 'R5.3 build failed' }

# Initial checkpoint: handshake tests only
docker compose --env-file "$hostEnv" -f "$compose" run --rm test-runner `
  python -m pytest -v -x -p no:cacheprovider `
  test_xcwado_r53.py::test_r53_01_missing_idc_certificate `
  test_xcwado_r53.py::test_r53_02_untrusted_client_ca
if ($LASTEXITCODE -ne 0) { throw 'R5.3 TLS handshake tests failed' }

# Then full suite
docker compose --env-file "$hostEnv" -f "$compose" run --rm test-runner
$testExitCode = $LASTEXITCODE

# The --rm runner is normally removed automatically.
docker compose --env-file "$hostEnv" -f "$compose" down --remove-orphans
if ($testExitCode -ne 0) { throw 'R5.3 failed; inspect logs' }
```

**Expected:** `4 passed`. Initial handshake-only run: `2 passed`. Do not claim completion until both tests and their result types are observed. All requests use the live lab and can issue a real short-lived grant.

## Cleanup and publication

After collecting result summaries, remove both temporary plaintext passphrase files:

```powershell
Remove-Item 'C:\deploy\ImagingGateway\idc-key-passphrase.txt' -Force -ErrorAction Stop
Remove-Item 'C:\deploy\ImagingGateway\r53-alt-key-passphrase.txt' -Force -ErrorAction Stop
```

This deletes temporary password files; it does not guarantee forensic/physical secure erasure. Delete the alternative certificate/key when no longer needed and follow the lab's PKI lifecycle process. Do **not** delete or change the existing authorized IDC credential or CA key.

Before committing:

```powershell
cd C:\ImagingGateway
git status --short
git add -- e2e/r52/Dockerfile.r53 e2e/r52/compose.r53.yml `
  e2e/r52/requirements-r53.txt e2e/r52/r53-config.example.json `
  e2e/r52/test_xcwado_r53.py e2e/r52/README-R53.md
git diff --cached --check
git diff --cached --name-only
```

Only push the six new, **non-secret** files after successful tests. R5.2 files and runtime services are unchanged.

## Limits and interpretation

- R53-01/02 use TLS 1.2. Further TLS 1.3 conformance testing is a separate improvement.
- R53-03 proves that a valid CA chain alone does not grant access to IIG: allowlist enforcement still applies.
- R53-04 proves that a different IDC certificate cannot redeem a grant issued to the authorized IDC, even though the public ingress requires only certificate presentation at the TLS layer. It also proves that a failed fingerprint match did **not** consume the grant in this scenario.
- These are **active, live integration tests** against a laboratory environment, not a cross-border PKI or ATNA certification.
- Never publish raw certificate private keys, CA private keys, passphrases, grant references, PHI, or DICOM payloads in result reports.
