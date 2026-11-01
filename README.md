# ImagingGateway

Java proof of concept (PoC) for **IHE XC-WADO retrieval**, DICOMweb WADO-RS streaming, and an **experimental secure Gateway Bypass redirect**. It provides an Initiating Imaging Gateway (IIG) and a Responding Imaging Gateway (IRG) from the same Spring Boot application, selected through configuration.

> **Status:** Experimental implementation for interoperability and security testing. This repository is **not** a production-ready implementation or a declaration of conformance to a finalized IHE Gateway Bypass option. CP-RAD-575 / RAD-1XY remain specification work in progress; the behavior documented here reflects the current PoC code and deployment.

## 1. Scope and architecture

```text
       XC-WADO / HTTPS (mTLS)               XC-WADO / HTTPS (mTLS)
IDC --------------------------------> IIG --------------------------> IRG
                                     |                                |
                                     |                                | WADO-RS / HTTPS (mTLS)
                                     |                                v
                                     |                           DICOM Proxy
                                     |                                |
                                     |                         PACS / VNA / backend
                                     |
               Conventional retrieval: DICOM response streamed back via IRG and IIG

               Experimental bypass: a validated HTTP 307 is propagated back
               through the gateways; public download/redemption is outside
               this Java gateway repository.
```

The same JAR runs as either gateway:

| Role | Docker Compose service | Container | Host binding | Purpose |
| --- | --- | --- | --- | --- |
| IIG | `xc-wado-initiating-gateway` | `initiating-gateway` | `8443:8443` | Resolves target community, issues IDC Binding, forwards XC-WADO |
| IRG | `xc-wado-responding-gateway` | `responding-gateway` | `127.0.0.1:8444:8443` | Resolves retrieval location, constructs WADO-RS, applies redirect policy |


The repository supports both a combined Docker Compose deployment and independent role-specific deployments.

- `docker-compose.yml` is the default entry point and combines both gateway services using Docker Compose `extends`.
- `compose.iig.yml` runs only the Initiating Imaging Gateway.
- `compose.irg.yml` runs only the Responding Imaging Gateway.

In the current single-host laboratory, both gateways use the externally managed `imaging-gateway-control-net` network. The IRG is additionally connected to `dicom_proxy_network`.

When the gateways are deployed on separate hosts, the IIG-to-IRG connection must use a network-reachable HTTPS endpoint with valid certificate hostname verification. Docker bridge networking is not shared between physical hosts.

The DICOM Proxy, authorization service, download endpoint, and imaging backend are maintained outside this repository.

The PoC maps its flows to these IHE/DICOM concepts:

| Transaction/concept | PoC role | Scope in this repository |
| --- | --- | --- |
| **RAD-160 / XC-WADO** | Gateway-to-gateway retrieval | XC-WADO URL construction and forwarding |
| **RAD-107 / WADO-RS** | Retrieval from imaging source | IRG builds DICOMweb requests to the registered endpoint |
| **RAD-1XY / Gateway Bypass (experimental)** | Redirected payload retrieval | Gateway-side detection, validation, and propagation of designated HTTP 307 responses; public grant redemption is external |

The application is **GET-only** for its defined retrieval routes. It is not a general DICOMweb proxy and does not implement QIDO-RS or STOW-RS endpoints.

## 2. HTTP retrieval interface

The Java controller exposes three GET variants, with the same base path in IIG and IRG modes:

```text
/wado-rs/homeCommunityId/{homeCommunityId}/RetrieveLocationUID/{retrieveLocationUid}/studies/{studyUid}
/wado-rs/homeCommunityId/{homeCommunityId}/RetrieveLocationUID/{retrieveLocationUid}/studies/{studyUid}/series/{seriesUid}
/wado-rs/homeCommunityId/{homeCommunityId}/RetrieveLocationUID/{retrieveLocationUid}/studies/{studyUid}/series/{seriesUid}/instances/{instanceUid}
```

The optional **case-sensitive** query parameter currently accepted by the controller is `RetrieveURL` (uppercase `URL`). This is the implemented PoC spelling; do not silently substitute `RetrieveUrl` or `retrieveURL` in tests. Other DICOMweb query parameters are preserved as described below.

Relevant request headers propagated by `RequestForwarding` are `Accept`, `MediaType`, and `Prefer`. The IIG also issues `IHE-XC-WADO-IDC-Binding` on the forwarded request. If `Accept` is absent, the IIG signer sets it to `application/dicom`.

### Type A addressing

When `RetrieveURL` is absent:

1. The IIG looks up `homeCommunityId` in `gateway.routing.communities` to identify the IRG.
2. The IIG forwards the XC-WADO path and query and adds the signed IDC Binding.
3. The IRG looks up `RetrieveLocationUID` in `gateway.routing.locations` within its configured local community.
4. The IRG builds a WADO-RS URI at the **registered** endpoint, excluding XC-WADO-only path segments.
5. The response is streamed back through the gateways unless a redirect is handled.

### Type B addressing

When `RetrieveURL` is present:

1. The IIG preserves it in the gateway-to-gateway XC-WADO request.
2. The IRG validates that the supplied HTTPS endpoint matches the **configured endpoint** for the `RetrieveLocationUID` after the implementation's URI normalization.
3. The IRG uses the configured endpoint, **not an arbitrary client-selected address**.
4. The IRG removes `RetrieveURL` from the downstream WADO-RS query, preserving other parameters.

The controller rejects duplicate `RetrieveURL` parameters (including encoded names). An unrecognized community/location or a disallowed URL fails rather than falling back to unvalidated forwarding.

## 3. HTTP redirection behavior

The Java HTTP client has automatic redirects disabled. `GatewayRedirectPolicy` and `WadoRedirectExecutor` evaluate responses explicitly.

### Conventional redirects

Redirect status codes `301`, `302`, `303`, `307`, and `308` can be followed for retrieval **only when** policy checks succeed:

- The destination is an absolute HTTPS URI after resolving `Location`.
- The DICOM resource path and raw query are unchanged.
- Cross-origin redirects require the destination origin to be in `gateway.redirect.allowed-origins`.
- Generic credentials and `IHE-XC-WADO-IDC-Binding` are **not** forwarded to another origin by automatic redirects.
- Redirect loops and excessive hops are rejected (`gateway.redirect.max-hops`, default `3`).

An ordinary HTTP `307` without Gateway Bypass markers may therefore be followed even when the caller omitted `Prefer`, or supplied a different preference. Merely receiving `307` does **not** mean Gateway Bypass was negotiated.

### Experimental Gateway Bypass redirect

The relevant PoC signaling is:

```http
Prefer: IHE-XC-WADO-gateway-bypass
```

A designated bypass response uses HTTP `307` with:

```http
Preference-Applied: IHE-XC-WADO-gateway-bypass
IHE-XC-WADO-grantReference: <opaque-grant-reference>
Location: https://<authorized-public-endpoint>/<resource-path>
Cache-Control: no-store
```

For the gateway to propagate a bypass response, the implementation checks that bypass was requested and properly indicated, `Location` is absolute HTTPS, the grant reference is present and satisfies syntax/size constraints, `Cache-Control` includes `no-store`, and a positive payload length is not declared. An unsolicited or malformed bypass is rejected; it is **not** silently treated as an ordinary redirect.

The validated `307` is propagated by the Java gateways. **The separate public download request and one-time/short-lived grant redemption are responsibilities of the external DICOM Proxy/authorization/download components, not implementations provided by this repository.** Do not infer their full security properties from the gateway tests alone.

These header names and conventions describe the **current PoC**, not a claim that CP-RAD-575 or RAD-1XY have been finalized.

## 4. Security architecture

### Incoming HTTPS and mTLS

Both containers expose HTTPS on application port `8443`; the imported routing YAML configures `server.ssl.client-auth: need` with certificate and trust paths. A servlet filter additionally requires the incoming peer certificate to have a SHA-256 fingerprint in `gateway.inbound.allowed-client-sha256`.

- IIG inbound allowlist: authorized **IDC client** certificate(s).
- IRG inbound allowlist: authorized **IIG outbound client** certificate(s).
- Missing client certificate -> HTTP `401`; certificate absent from the allowlist -> HTTP `403` (once the request reaches the filter).

TLS handshake failures may occur earlier, before any HTTP response. Fingerprints are **not private keys**; they are environment-specific authorization configuration.

### Outbound mTLS

`OutboundHttpClientConfig` creates an Apache HttpClient TLS context from an external CA certificate and client PKCS#12 keystore/password file. Both gateway modes require outbound TLS material at startup. TLS 1.2/1.3 and hostname verification are configured.

- IIG -> IRG: outbound HTTPS with client certificate.
- IRG -> DICOM Proxy: outbound HTTPS with client certificate.

### IDC Binding assertion

On the IIG, `ConsumerBindingSigner` issues a signed compact JWT-like assertion in `IHE-XC-WADO-IDC-Binding`:

- `RS256` / SHA-256 with RSA; private key loaded from an external PKCS#8 PEM file, at least 2048 bits.
- `iss`, `aud`, `iat`, `nbf`, `exp` (**60 seconds after issuance**), and `jti`.
- `cnf` with `x5t#S256`, binding the assertion to the IDC peer certificate fingerprint.
- `method` (`GET`), DICOM `resource`, query context **excluding `RetrieveURL`**, and `accept`.

The IRG currently checks the binding header's basic format and forwards it downstream when present; **it does not implement full cryptographic verification of that assertion**. Such verification is an external authorization-service concern in the broader PoC. Do not describe a cryptographic check by the IRG that is not present in its Java implementation.

### Security boundaries and limitations

- No private keys, keystores, passwords, or environment-specific client allowlists should be committed.
- `.gitignore` reduces accidental commits; `.dockerignore` restricts the build context. Neither replaces secret scanning, access control, or key lifecycle management.
- The Java application does not contain a complete ATNA audit service or a centralized authorization server. Application logs are not equivalent to formally correlated audit records.
- The configured client allowlist and trust material are specific to this local lab; the deployment is not a standardized cross-border PKI trust model.

## 5. Prerequisites


The reference deployment targets Windows with Docker Desktop. Host-specific configuration is stored outside the Git repository.

Recommended local layout:

- `C:\ImagingGateway` - Git repository, source code, Dockerfile and Compose files.
- `C:\deploy\ImagingGateway\host.env` - Host-specific deployment configuration.
- `C:\certs` - External certificates, private keys, keystores and inbound certificate allowlists.

The `host.env` file defines the certificate root, published ports, bind addresses, gateway routing endpoints and the shared Docker network name.

The role-specific Compose files require only their own certificate and environment configuration, together with the external Docker networks used by that role.

For a combined single-host deployment, both `imaging-gateway-control-net` and `dicom_proxy_network` must exist. The latter is provided by the separate DICOM Proxy infrastructure.

Required components:

1. Docker Desktop with Linux containers and Docker Compose; PowerShell for the commands below.
2. A pre-existing external `dicom_proxy_network`, provided by the separate DICOM Proxy stack.
3. A reachable DICOM Proxy/backend at the HTTPS endpoint configured in `config-local/irg-routing.yml` (replace lab-specific addresses when deploying elsewhere).
4. Server certificates, trust CA files, client PKCS#12 keystores and their password files at the exact **host paths referenced in `docker-compose.yml`**.
5. The IIG signing private key at the configured host path, mounted at `/etc/imaginggateway/certs/iig-binding.key`.
6. Two **external** allowlist environment files:

```text
C:\certs\gateways\access-control\iig.env
C:\certs\gateways\access-control\irg.env
```

Each file defines its gateway's incoming client certificate fingerprint(s):

```dotenv
# iig.env -- actual IDC client certificate SHA-256
IIG_ALLOWED_CLIENT_SHA256=<64-hex-character-sha256-fingerprint>
```

```dotenv
# irg.env -- actual IIG outbound client certificate SHA-256
IRG_ALLOWED_CLIENT_SHA256=<64-hex-character-sha256-fingerprint>
```

The values are required at application startup. The filter accepts comma-separated SHA-256 fingerprints, with or without colon separators. Do not commit the environment files. `env_file` injects them into each container, and Spring expands `${IIG_ALLOWED_CLIENT_SHA256}` / `${IRG_ALLOWED_CLIENT_SHA256}` in the imported YAML.

The checked-in routing files are deliberately retained in Git because they document the gateway topology; only the concrete inbound allowlists are externalized. Their existing UIDs, hostnames, and paths are **lab-specific examples**, not portable deployment defaults.

## 6. Configuration reference

| File | Role |
| --- | --- |
| `src/main/resources/application.yml` | Port `8443`, baseline TLS settings, default mode and logging |
| `config-local/iig-routing.yml` | IIG inbound TLS, IDC allowlist placeholder, signing key, community resolution, outbound mTLS |
| `config-local/irg-routing.yml` | IRG inbound TLS, IIG allowlist placeholder, location resolution, outbound mTLS |
| `docker-compose.yml` | Default combined IIG + IRG deployment using `extends` |
| `compose.iig.yml` | Independent IIG service definition, mTLS mounts and environment |
| `compose.irg.yml` | Independent IRG service definition, mTLS mounts and DICOM Proxy network |
| `C:\deploy\ImagingGateway\host.env` | External host-specific ports, paths, endpoints and network configuration; not versioned in Git |
| `Dockerfile` | Maven build stage and Java 21 runtime image |
| `.dockerignore` | Restricts Docker build context to `pom.xml`, `src/`, and Dockerfile |

Selected properties:

| Property | Purpose |
| --- | --- |
| `gateway.mode` | `initiating` or `responding` |
| `gateway.routing.communities` | Map from `homeCommunityId` to HTTPS IRG base endpoint |
| `gateway.routing.local-community-id` | Community served by the IRG |
| `gateway.routing.locations` | Registered `RetrieveLocationUID` -> community and HTTPS source endpoint |
| `gateway.inbound.allowed-client-sha256` | Incoming peer certificate SHA-256 allowlist |
| `gateway.outbound.tls.*` | CA, client keystore and password file for outbound mTLS |
| `gateway.consumer-binding.*` | IIG signing issuer, audience and private key path |
| `gateway.redirect.max-hops` | Maximum conventional redirect hops |
| `gateway.redirect.allowed-origins` | Optional explicit allowlist of other HTTPS origins for conventional redirects |
| `gateway.upstream.auth.type` | `NONE` (default), `BASIC` or `BEARER` for upstream requests |

The configured gateway routing is registry-based. `RetrieveURL` cannot override a registered source endpoint merely by appearing in a request.


## 7. Build and deployment

### 7.1. Compose deployment models

Three Compose files are available:

| File | Project | Services |
| --- | --- | --- |
| `docker-compose.yml` | `imaginggateway` | IIG + IRG |
| `compose.iig.yml` | `imaginggateway-iig` | IIG |
| `compose.irg.yml` | `imaginggateway-irg` | IRG |

The default Compose file reuses the role-specific service definitions through `extends`. Gateway configuration is maintained in the role-specific files to avoid duplication.

Do not start the combined project and independent projects simultaneously on the same Docker Engine: the services use fixed container names and published ports.

### 7.2. Load external deployment configuration

From PowerShell:

```powershell
cd C:\ImagingGateway

$env:COMPOSE_ENV_FILES = "C:\deploy\ImagingGateway\host.env"

docker compose config --quiet
```

Alternatively, supply the file explicitly:

```powershell
docker compose --env-file `
    "C:\deploy\ImagingGateway\host.env" `
    config --quiet
```

### 7.3. Prepare external networks

The combined single-host deployment requires two external Docker networks:

```powershell
docker network inspect imaging-gateway-control-net
docker network inspect dicom_proxy_network
```

If the control network does not exist, create it:

```powershell
docker network create `
    --driver bridge `
    imaging-gateway-control-net
```

The `dicom_proxy_network` network is managed by the external DICOM Proxy stack and must not be replaced or deleted by this project.

### 7.4. Combined deployment

Start both gateways:

```powershell
docker compose up -d --build
docker compose ps
```

Start only the IIG service:

```powershell
docker compose up -d xc-wado-initiating-gateway
```

Start only the IRG service:

```powershell
docker compose up -d xc-wado-responding-gateway
```

Selecting one service does not stop other already-running services.

The combined deployment uses the Compose project name `imaginggateway`.

### 7.5. Independent role-specific deployments

Start only the IIG:

```powershell
docker compose -f .\compose.iig.yml up -d --build
```

Start only the IRG:

```powershell
docker compose -f .\compose.irg.yml up -d --build
```

Inspect each project independently:

```powershell
docker compose -f .\compose.iig.yml ps
docker compose -f .\compose.irg.yml ps
```

Stop each project independently:

```powershell
docker compose -f .\compose.iig.yml down
docker compose -f .\compose.irg.yml down
```

In a single-host laboratory, both role-specific deployments share the external `imaging-gateway-control-net`. Only the IRG connects to `dicom_proxy_network`.

### 7.6. Verify networking

```powershell
docker network inspect imaging-gateway-control-net `
    --format '{{range .Containers}}{{.Name}} {{end}}'

docker network inspect dicom_proxy_network `
    --format '{{range .Containers}}{{.Name}} {{end}}'
```

Verify the IRG Docker DNS alias:

```powershell
docker run --rm `
    --network imaging-gateway-control-net `
    busybox:1.36 `
    nslookup responding-gateway
```

The IRG must resolve by hostname. Container IP addresses must not be hard-coded.

### 7.7. Verify logs

```powershell
docker logs --tail 100 initiating-gateway
docker logs --tail 100 responding-gateway
```

For functional validation, run the established XC-WADO Type A, Type B, conventional redirect and experimental Gateway Bypass scenarios.

The Dockerfile builds the Java 21 application with `mvn package -DskipTests`. This does not execute the complete test suite. Run `mvn verify` separately before releasing changes.

### 7.8. Multi-host deployment considerations

For deployments where the IIG and IRG run on different physical hosts:

- Deploy the role-specific Compose files on their respective hosts.
- Configure `IRG_BASE_URL` with a reachable HTTPS hostname and port.
- Ensure the IRG server certificate contains the correct DNS name or IP address in its SAN.
- Restrict the exposed IRG port using host firewall rules.
- Maintain the existing outbound and inbound mTLS trust relationships.
- Ensure the IDC can reach the protected public download endpoint for experimental Gateway Bypass retrieval.
- Do not assume that a Docker bridge network spans multiple physical hosts.

The transition to physically distributed hosts is planned for R4.3 and is not validated by the current single-host deployment.

## 8. Tests and validation

The repository contains **40 JUnit tests across eight test classes** (at the time of this documentation):

| Test class | Main coverage |
| --- | --- |
| `InitiatingGatewayContextTest` | Spring context, IIG builder and XC-WADO route |
| `RespondingGatewayContextTest` | Spring context, IRG builder and XC-WADO route |
| `RoutingResolutionTest` | Type A, Type B, authorized/unauthorized locations and query forwarding |
| `RequestForwardingTest` | Header preservation, `RetrieveURL` handling and duplicate rejection |
| `ConsumerBindingSignerTest` | Signing, certificate binding and assertion claims |
| `GatewayClientAuthorizationFilterTest` | Incoming certificate allowlist behavior |
| `GatewayRedirectPolicyTest` | Conventional redirects, bypass markers and security restrictions |
| `WadoRedirectExecutorTest` | Redirect follow/propagation and loop rejection |

Run all tests in a disposable Java 21/Maven container:

```powershell
cd C:\ImagingGateway

docker run --rm `
    --mount "type=bind,source=$((Get-Location).Path),target=/workspace" `
    -v imaginggateway-m2:/root/.m2 `
    -w /workspace `
    maven:3.9-eclipse-temurin-21 `
    mvn -B clean verify
```

Expected result for the validated baseline: **40 tests, no failures, `BUILD SUCCESS`**, and a repackaged Spring Boot JAR.

**Important coverage distinction:** the Spring context tests use mocked infrastructure. The full test suite does **not** prove an end-to-end mTLS handshake, successful DICOM retrieval, authorization-service validation of IDC Binding, grant redemption, or ATNA audit compliance.

For complete local regression, separately exercise the deployed environment with valid client certificates and real/simulated imaging components:

- XC-WADO Type A retrieval through IIG -> IRG -> DICOM Proxy.
- XC-WADO Type B with a registered `RetrieveURL`; a mismatched URL must be rejected.
- A conventional `307` accepted and followed under the redirect policy.
- An unsolicited or malformed Gateway Bypass `307` rejected.
- An authorized experimental Gateway Bypass `307` propagated, with downstream grant redemption checked in the external proxy environment.
- Unauthorized or absent inbound certificates rejected at the TLS/filter boundary.

| Test | Observed result | Status |
| --- | --- | --- |
| SEC-04: Missing grant reference | HTTP 401 `grant_required` | Passed |
| SEC-05: Grant replay | HTTP 409 `grant_already_consumed` | Passed |
| SEC-06: Expired grant | HTTP 410 `grant_expired` | Passed |
| SEC-07: Different IDC certificate | HTTP 403 `idc_certificate_mismatch` | Passed |
| SEC-08: Modified DICOM resource | HTTP 403 `request_context_mismatch` | Passed |

Existing local scenarios such as **D4-REG-03** are executed against the broader lab stack; their Postman collections/scripts and external services are **not bundled in this repository**. No automated end-to-end conformance result is claimed.

## 9. Source code layout

```text
src/main/java/org/medicalimaginglab/gateway/
  ImagingGatewayApplication.java
  api/        HTTP XC-WADO endpoint and streaming response
  config/     Mode, async streaming, TLS and configuration properties
  redirect/   Conventional and experimental bypass redirect policy/execution
  retrieval/  XC-WADO/WADO-RS outbound request construction and forwarding
  routing/    Community and registered retrieval-location resolvers
  security/   Certificate fingerprint filter and IIG IDC Binding signer

src/test/java/org/medicalimaginglab/gateway/
  ...         Tests organized by feature, plus IIG/IRG context tests
```

## 10. Known limitations and future work

- **PoC status:** experimental local implementation; not intended for clinical production use.
- **Specification work:** CP-RAD-575 / RAD-1XY security, certificate propagation and audit requirements remain subject to ongoing agreement; the signaling here is an implementation snapshot, not an IHE interoperability guarantee.
- **External components:** public download, grant issuance/redemption, authorization-service validation, DICOM Proxy, and PACS/VNA are maintained outside this repository.
- **Trust:** certificates and fingerprints are explicitly configured for the lab; there is no general-purpose cross-border PKI discovery or trust-governance implementation here.
- **Audit:** application log lines are not a complete, correlated IHE ATNA audit trail across RAD-160, RAD-107, and the redirected transaction.
- **Tests:** unit/context coverage exists; automated cross-container mTLS and end-to-end retrieval/regression tests remain to be added.
- **Deployment:** Role-specific Compose projects and externalized infrastructure parameters support future multi-host deployment. Cross-host connectivity, DNS, certificate SAN validation, firewall configuration and end-to-end mTLS between physical hosts must still be validated.
- **Operational hardening:** further work is required for secret lifecycle, certificate rotation, incident handling, observability, and production service controls.

## 11. References and license

- [DICOM PS3.18 — Web Services](https://dicom.nema.org/medical/dicom/current/output/html/part18.html)
- [IHE Radiology Technical Framework](https://www.ihe.net/resources/technical_frameworks/#radiology)
- See [`LICENSE`](LICENSE) for repository licensing.

