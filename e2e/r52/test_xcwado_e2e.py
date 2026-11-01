"""R5.2: live, opt-in XC-WADO / RAD-1XY regression from the IDC side.

No sensitive values (grant, client certificate, DICOM content) are printed.
Tests use new grants; do not run in parallel.
"""

from __future__ import annotations

import json
import os
import re
import ssl
import time
from dataclasses import dataclass
from pathlib import Path
from urllib.parse import parse_qsl, urlencode, urlsplit, urlunsplit

import certifi
import httpx
import pytest


PREFERENCE = "IHE-XC-WADO-gateway-bypass"
GRANT_HEADER = "IHE-XC-WADO-grantReference"
ACCEPT = 'multipart/related; type="application/dicom"'
UID_RE = re.compile(r"[0-9]+(?:\.[0-9]+)*\Z")
GRANT_RE = re.compile(r"[A-Za-z0-9_-]{32}\Z")

pytestmark = pytest.mark.e2e


@dataclass(frozen=True)
class Settings:
    iig_base_url: str
    download_origin: str
    iig_ca_pem: str
    download_ca_pem: str | None
    idc_client_cert_pem: str
    idc_client_key_pem: str
    home_community_id: str
    retrieve_location_uid: str
    study_uid: str
    series_uid: str
    retrieve_url: str
    grant_ttl_seconds: int
    min_dicom_bytes: int


def origin(value: str) -> str:
    parsed = urlsplit(value)
    if (
        parsed.scheme != "https"
        or not parsed.hostname
        or parsed.username is not None
        or parsed.password is not None
        or parsed.fragment
        or (parsed.port is not None and parsed.port < 1)
    ):
        raise ValueError("Expected an absolute HTTPS URL without credentials/fragment")
    return f"https://{parsed.hostname.lower()}:{parsed.port or 443}"


def require_pem(value: str | None, field: str) -> str:
    if not isinstance(value, str) or not value.startswith("/certs/"):
        raise ValueError(f"{field} must point to an external /certs/ PEM/CA file")
    p = Path(value)
    if not p.is_file():
        raise ValueError(f"{field} file is not mounted: {value}")
    return value


@pytest.fixture(scope="session")
def settings() -> Settings:
    path = os.environ.get("R52_CONFIG_FILE")
    if path != "/run/r52-config.json":
        pytest.fail("R5.2 only runs with the dedicated /run/r52-config.json mount")
    with open(path, encoding="utf-8") as f:
        data = json.load(f)

    required = (
        "iig_base_url", "download_origin", "iig_ca_pem",
        "idc_client_cert_pem", "idc_client_key_pem",
        "home_community_id", "retrieve_location_uid",
        "study_uid", "series_uid", "retrieve_url",
    )
    missing = [key for key in required if not data.get(key)]
    if missing:
        pytest.fail("Missing R5.2 configuration keys: " + ", ".join(missing))

    if urlsplit(data["iig_base_url"]).path not in ("", "/"):
        pytest.fail("iig_base_url must be the HTTPS origin, without /wado-rs")
    if urlsplit(data["download_origin"]).path not in ("", "/"):
        pytest.fail("download_origin must be the HTTPS origin only")
    if not urlsplit(data["retrieve_url"]).path.startswith("/dicomweb"):
        pytest.fail("retrieve_url must be the configured DICOMweb endpoint")

    for v in ("iig_base_url", "download_origin", "retrieve_url"):
        origin(data[v])
    for v in ("home_community_id", "retrieve_location_uid", "study_uid", "series_uid"):
        if not UID_RE.fullmatch(data[v]) or len(data[v]) > 64:
            pytest.fail(f"Invalid DICOM identifier in {v}")

    ca_download = data.get("download_ca_pem")
    if ca_download is not None:
        ca_download = require_pem(ca_download, "download_ca_pem")

    ttl = int(data.get("grant_ttl_seconds", 60))
    if not 10 <= ttl <= 300:
        pytest.fail("grant_ttl_seconds must be within 10..300 for this test suite")
    min_bytes = int(data.get("min_dicom_bytes", 1024))
    if not 0 < min_bytes <= 100_000_000:
        pytest.fail("min_dicom_bytes outside supported bounds")

    return Settings(
        iig_base_url=data["iig_base_url"].rstrip("/"),
        download_origin=data["download_origin"].rstrip("/"),
        iig_ca_pem=require_pem(data["iig_ca_pem"], "iig_ca_pem"),
        download_ca_pem=ca_download,
        idc_client_cert_pem=require_pem(data["idc_client_cert_pem"], "idc_client_cert_pem"),
        idc_client_key_pem=require_pem(data["idc_client_key_pem"], "idc_client_key_pem"),
        home_community_id=data["home_community_id"],
        retrieve_location_uid=data["retrieve_location_uid"],
        study_uid=data["study_uid"],
        series_uid=data["series_uid"],
        retrieve_url=data["retrieve_url"],
        grant_ttl_seconds=ttl,
        min_dicom_bytes=min_bytes,
    )


def read_idc_key_password() -> str:
    """Read the key passphrase from a read-only, external secret mount.

    The password is never accepted via JSON, command-line argument or env var.
    Missing secrets fail explicitly rather than prompting on stdin.
    """
    secret_path = os.environ.get("R52_IDC_KEY_PASSWORD_FILE")
    if secret_path != "/run/secrets/idc-key-passphrase":
        pytest.fail("R5.2 requires the dedicated IDC key secret mount")
    secret_file = Path(secret_path)
    if not secret_file.is_file():
        pytest.fail("R5.2 IDC key passphrase secret is not mounted")
    password = secret_file.read_text(encoding="utf-8").rstrip("\r\n")
    if not password:
        pytest.fail("R5.2 IDC key passphrase secret is empty")
    return password


def tls_context(s: Settings, *, for_download: bool) -> ssl.SSLContext:
    ca = s.download_ca_pem if for_download else s.iig_ca_pem
    ctx = ssl.create_default_context(cafile=ca or certifi.where())
    ctx.minimum_version = ssl.TLSVersion.TLSv1_2
    ctx.load_cert_chain(
        certfile=s.idc_client_cert_pem,
        keyfile=s.idc_client_key_pem,
        password=read_idc_key_password(),
    )
    return ctx


@pytest.fixture(scope="session")
def iig(settings: Settings):
    with httpx.Client(
        verify=tls_context(settings, for_download=False),
        follow_redirects=False,
        trust_env=False,
        timeout=httpx.Timeout(connect=15, read=120, write=15, pool=15),
    ) as client:
        yield client


@pytest.fixture(scope="session")
def public(settings: Settings):
    with httpx.Client(
        verify=tls_context(settings, for_download=True),
        follow_redirects=False,
        trust_env=False,
        timeout=httpx.Timeout(connect=15, read=120, write=15, pool=15),
    ) as client:
        yield client


def wado_url(s: Settings, addressing: str) -> str:
    assert addressing in ("A", "B")
    path = (
        f"/wado-rs/homeCommunityId/{s.home_community_id}"
        f"/RetrieveLocationUID/{s.retrieve_location_uid}"
        f"/studies/{s.study_uid}/series/{s.series_uid}"
    )
    query = "?" + urlencode({"RetrieveURL": s.retrieve_url}) if addressing == "B" else ""
    return s.iig_base_url + path + query


def assert_public_target(s: Settings, target: str) -> None:
    parsed = urlsplit(target)
    assert origin(target) == origin(s.download_origin), "Redirect to unexpected origin"
    assert parsed.path.startswith("/dicomweb/studies/"), "Redirect path outside DICOMweb"
    assert f"/studies/{s.study_uid}/series/{s.series_uid}" in parsed.path, (
        "Redirect refers to an unexpected DICOM study/series"
    )
    assert not any(
        name.casefold() in {"grantreference", "ihe-xc-wado-grantreference"}
        for name, _ in parse_qsl(parsed.query, keep_blank_values=True)
    ), "Grant reference must never be in the redirect URL"


def issue_redirect(s: Settings, iig: httpx.Client, addressing: str) -> tuple[str, str]:
    response = iig.get(
        wado_url(s, addressing),
        headers={"Accept": ACCEPT, "Prefer": PREFERENCE},
    )
    assert response.status_code == 307, (
        f"Type {addressing}: expected bypass 307, got HTTP {response.status_code}"
    )
    assert response.headers.get("Preference-Applied", "").casefold() == PREFERENCE.casefold()
    assert "no-store" in response.headers.get("Cache-Control", "").lower()
    assert response.headers.get("Location"), "Missing redirect Location"
    grant = response.headers.get(GRANT_HEADER, "")
    assert GRANT_RE.fullmatch(grant), "Missing or invalid opaque grant reference"
    target = response.headers["Location"]
    assert_public_target(s, target)
    return target, grant


def consume_payload(
    client: httpx.Client,
    url: str,
    *,
    grant: str | None = None,
    min_bytes: int,
) -> int:
    headers = {"Accept": ACCEPT}
    if grant is not None:
        headers[GRANT_HEADER] = grant
    with client.stream("GET", url, headers=headers) as response:
        assert response.status_code == 200, f"Expected DICOM HTTP 200, got {response.status_code}"
        mime = response.headers.get("Content-Type", "").lower()
        assert "multipart/related" in mime, f"Unexpected DICOM Content-Type: {mime!r}"
        count = sum(len(chunk) for chunk in response.iter_raw(chunk_size=64 * 1024))
    assert count >= min_bytes, f"DICOM payload too small ({count} bytes)"
    return count


def assert_http_error(
    client: httpx.Client,
    url: str,
    headers: dict[str, str],
    *,
    status: int,
    detail: str,
) -> None:
    response = client.get(url, headers=headers)
    assert response.status_code == status, (
        f"Expected HTTP {status}/{detail}, received HTTP {response.status_code}"
    )
    assert response.json().get("detail") == detail, (
        f"Expected error detail {detail!r}, received a different reason"
    )
    assert "no-store" in response.headers.get("Cache-Control", "").lower()


@pytest.mark.smoke
def test_r52_01_type_a_conventional(settings, iig):
    consume_payload(iig, wado_url(settings, "A"), min_bytes=settings.min_dicom_bytes)


@pytest.mark.smoke
def test_r52_02_type_b_conventional(settings, iig):
    consume_payload(iig, wado_url(settings, "B"), min_bytes=settings.min_dicom_bytes)


@pytest.mark.smoke
def test_r52_03_type_a_bypass_307(settings, iig):
    issue_redirect(settings, iig, "A")


@pytest.mark.smoke
def test_r52_04_type_b_bypass_307(settings, iig):
    issue_redirect(settings, iig, "B")


@pytest.mark.smoke
def test_r52_05_type_a_bypass_download(settings, iig, public):
    url, grant = issue_redirect(settings, iig, "A")
    consume_payload(public, url, grant=grant, min_bytes=settings.min_dicom_bytes)


@pytest.mark.smoke
def test_r52_06_type_b_bypass_download(settings, iig, public):
    url, grant = issue_redirect(settings, iig, "B")
    consume_payload(public, url, grant=grant, min_bytes=settings.min_dicom_bytes)


def test_r52_07_missing_grant(settings, iig, public):
    url, _grant = issue_redirect(settings, iig, "A")
    assert_http_error(
        public, url, {"Accept": ACCEPT},
        status=401, detail="grant_required",
    )


def test_r52_08_replay_grant(settings, iig, public):
    url, grant = issue_redirect(settings, iig, "A")
    consume_payload(public, url, grant=grant, min_bytes=settings.min_dicom_bytes)
    assert_http_error(
        public, url, {"Accept": ACCEPT, GRANT_HEADER: grant},
        status=409, detail="grant_already_consumed",
    )


def test_r52_09_changed_resource(settings, iig, public):
    url, grant = issue_redirect(settings, iig, "A")
    parts = urlsplit(url)
    path, _, last_uid = parts.path.rpartition("/")
    assert UID_RE.fullmatch(last_uid), "The test expects a valid DICOM UID"
    uid_prefix, separator, uid_suffix = last_uid.rpartition(".")
    assert separator and uid_suffix.isdigit(), "Expected a dotted series UID"
    modified_uid = uid_prefix + "." + str(int(uid_suffix) + 1)
    assert len(modified_uid) <= 64
    modified = urlunsplit((
        parts.scheme, parts.netloc,
        path + "/" + modified_uid,
        parts.query, "",
    ))
    assert_public_target(settings, url)
    assert origin(modified) == origin(settings.download_origin)
    assert_http_error(
        public, modified, {"Accept": ACCEPT, GRANT_HEADER: grant},
        status=403, detail="request_context_mismatch",
    )


def test_r52_10_accept_mismatch(settings, iig, public):
    url, grant = issue_redirect(settings, iig, "A")
    assert_http_error(
        public, url,
        {"Accept": 'multipart/related; type="application/dicom"; transfer-syntax=1.2.840.10008.1.2.1',
         GRANT_HEADER: grant},
        status=406, detail="accept_mismatch",
    )


@pytest.mark.slow
def test_r52_11_expired_grant(settings, iig, public):
    url, grant = issue_redirect(settings, iig, "A")
    time.sleep(settings.grant_ttl_seconds + 3)
    assert_http_error(
        public, url, {"Accept": ACCEPT, GRANT_HEADER: grant},
        status=410, detail="grant_expired",
    )
