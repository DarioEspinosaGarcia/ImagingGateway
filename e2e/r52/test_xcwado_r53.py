"""R5.3: live negative client-certificate tests for XC-WADO.

Requires an unchanged IIG/IDS deployment and external test-only certificates.
No grants, certificate keys, or response bodies are printed.
"""

from __future__ import annotations

import json
import os
import socket
import ssl
from datetime import datetime, timedelta, timezone
from pathlib import Path
from urllib.parse import urlsplit

import certifi
import httpx
import pytest
from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.x509.oid import ExtendedKeyUsageOID, NameOID

from test_xcwado_e2e import (
    ACCEPT,
    GRANT_HEADER,
    assert_http_error,
    consume_payload,
    issue_redirect,
    require_pem,
    settings,  # pytest fixture imported deliberately
    tls_context,
    wado_url,
)

pytestmark = pytest.mark.e2e


@pytest.fixture(scope="module")
def authorized_iig(settings):
    """Positive control: the existing authorized IDC must still reach IIG."""
    with httpx.Client(
        verify=tls_context(settings, for_download=False),
        follow_redirects=False,
        trust_env=False,
        timeout=httpx.Timeout(15.0, read=90.0),
    ) as client:
        yield client


@pytest.fixture(scope="module")
def baseline(settings, authorized_iig):
    # One valid control 307 is necessary before interpreting negative TLS
    # outcomes as policy enforcement rather than a broken deployment.
    url, _grant = issue_redirect(settings, authorized_iig, "A")
    return url


def verify_server_context(settings):
    # Client verifies the IIG's server certificate in every negative test.
    ctx = ssl.create_default_context(cafile=settings.iig_ca_pem)
    ctx.minimum_version = ssl.TLSVersion.TLSv1_2
    # Pin negative-handshake probes to TLS 1.2: client certificate validation
    # must complete during the initial TLS handshake, giving clear evidence.
    # TLS 1.3-specific handshake tests can be added separately.
    ctx.maximum_version = ssl.TLSVersion.TLSv1_2
    return ctx


def assert_client_certificate_tls_rejected(settings, context):
    """Require explicit client-auth TLS alert, not any network/HTTP failure."""
    target = urlsplit(wado_url(settings, "A"))
    assert target.hostname
    host = target.hostname
    port = target.port or 443
    request_target = target.path + ("?" + target.query if target.query else "")
    http_request = (
        f"GET {request_target} HTTP/1.1\r\n"
        f"Host: {host}:{port}\r\n"
        f"Accept: {ACCEPT}\r\n"
        "Connection: close\r\n\r\n"
    ).encode("ascii")

    try:
        with socket.create_connection((host, port), timeout=12) as raw:
            with context.wrap_socket(raw, server_hostname=host) as tls:
                tls.settimeout(12)
                tls.sendall(http_request)
                answer = tls.recv(256)
    except ssl.SSLError as exc:
        # A generic SSL error (including failure to validate the IIG's
        # server certificate) must NOT be counted as client-auth success.
        msg = str(exc).upper()
        client_auth_alerts = (
            "UNKNOWN_CA",
            "CERTIFICATE_REQUIRED",
            "BAD_CERTIFICATE",
            "HANDSHAKE_FAILURE",
            "PEER_DID_NOT_RETURN_A_CERTIFICATE",
            "ACCESS_DENIED",
            "CERTIFICATE_UNKNOWN",
        )
        if any(reason in msg for reason in client_auth_alerts):
            return
        pytest.fail(
            "TLS terminated, but not with a recognized client-certificate "
            "authentication alert. Review the IIG TLS logs. "
            f"SSL exception class: {type(exc).__name__}",
            pytrace=False,
        )
    except (OSError, TimeoutError) as exc:
        pytest.fail(
            "Transport failure cannot prove mTLS client-auth enforcement: "
            + type(exc).__name__,
            pytrace=False,
        )

    # A completed TLS handshake that delivers any HTTP response does not
    # satisfy these negative TLS tests. An empty close is also inconclusive.
    if not answer:
        pytest.fail("Connection closed without an identifiable TLS client-auth alert")
    pytest.fail("IIG accepted the TLS client without a trusted client certificate")


@pytest.fixture(scope="module")
def untrusted_identity(tmp_path_factory):
    """Client cert signed by a temporary, untrusted CA."""
    directory = tmp_path_factory.mktemp("r53-untrusted")
    ca_key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    client_key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    now = datetime.now(timezone.utc)
    issuer = x509.Name([
        x509.NameAttribute(NameOID.COMMON_NAME, "r53-untrusted-test-ca"),
    ])
    subject = x509.Name([
        x509.NameAttribute(NameOID.COMMON_NAME, "r53-untrusted-idc-test"),
    ])
    ca_certificate = (
        x509.CertificateBuilder()
        .subject_name(issuer)
        .issuer_name(issuer)
        .public_key(ca_key.public_key())
        .serial_number(x509.random_serial_number())
        .not_valid_before(now - timedelta(minutes=1))
        .not_valid_after(now + timedelta(hours=1))
        .add_extension(x509.BasicConstraints(ca=True, path_length=0), critical=True)
        .add_extension(
            x509.KeyUsage(
                digital_signature=True, content_commitment=False,
                key_encipherment=False, data_encipherment=False,
                key_agreement=False, key_cert_sign=True, crl_sign=True,
                encipher_only=False, decipher_only=False,
            ),
            critical=True,
        )
        .add_extension(x509.SubjectKeyIdentifier.from_public_key(ca_key.public_key()), critical=False)
        .sign(private_key=ca_key, algorithm=hashes.SHA256())
    )
    client_certificate = (
        x509.CertificateBuilder()
        .subject_name(subject)
        .issuer_name(issuer)
        .public_key(client_key.public_key())
        .serial_number(x509.random_serial_number())
        .not_valid_before(now - timedelta(minutes=1))
        .not_valid_after(now + timedelta(hours=1))
        .add_extension(x509.BasicConstraints(ca=False, path_length=None), critical=True)
        .add_extension(
            x509.KeyUsage(
                digital_signature=True, content_commitment=False,
                key_encipherment=False, data_encipherment=False,
                key_agreement=False, key_cert_sign=False, crl_sign=False,
                encipher_only=False, decipher_only=False,
            ),
            critical=True,
        )
        .add_extension(
            x509.ExtendedKeyUsage([ExtendedKeyUsageOID.CLIENT_AUTH]),
            critical=False,
        )
        .add_extension(x509.AuthorityKeyIdentifier.from_issuer_public_key(ca_key.public_key()), critical=False)
        .sign(private_key=ca_key, algorithm=hashes.SHA256())
    )

    key_file = directory / "untrusted.key"
    cert_file = directory / "untrusted-chain.crt"
    key_file.write_bytes(client_key.private_bytes(
        encoding=serialization.Encoding.PEM,
        format=serialization.PrivateFormat.PKCS8,
        encryption_algorithm=serialization.NoEncryption(),
    ))
    cert_file.write_bytes(
        client_certificate.public_bytes(serialization.Encoding.PEM)
        + ca_certificate.public_bytes(serialization.Encoding.PEM)
    )
    key_file.chmod(0o600)
    return str(cert_file), str(key_file)


def alt_config():
    path = os.getenv("R53_CONFIG_FILE")
    if path != "/run/r53-config.json":
        pytest.fail("R5.3 requires dedicated external /run/r53-config.json")
    data = json.loads(Path(path).read_text(encoding="utf-8"))
    cert = require_pem(data.get("alternate_idc_client_cert_pem"), "alternate_idc_client_cert_pem")
    key = require_pem(data.get("alternate_idc_client_key_pem"), "alternate_idc_client_key_pem")
    return cert, key


def alt_key_password():
    path = os.getenv("R53_ALT_KEY_PASSWORD_FILE")
    if path != "/run/secrets/alt-idc-key-passphrase":
        pytest.fail("R5.3 requires dedicated alternate IDC key secret mount")
    p = Path(path)
    if not p.is_file():
        pytest.fail("Alternate IDC key passphrase file not mounted")
    value = p.read_text(encoding="utf-8").rstrip("\r\n")
    if not value:
        pytest.fail("Alternate IDC key passphrase is empty")
    return value


@pytest.fixture(scope="module")
def alternate_identity(settings):
    cert, key = alt_config()
    primary = x509.load_pem_x509_certificate(Path(settings.idc_client_cert_pem).read_bytes())
    alternate = x509.load_pem_x509_certificate(Path(cert).read_bytes())
    assert primary.fingerprint(hashes.SHA256()) != alternate.fingerprint(hashes.SHA256()), (
        "Alternate IDC certificate must differ from the authorized IDC"
    )
    return cert, key


def alternate_ssl_context(settings, alternate_identity, *, for_download):
    ca = settings.download_ca_pem if for_download else settings.iig_ca_pem
    context = ssl.create_default_context(cafile=ca or certifi.where())
    context.minimum_version = ssl.TLSVersion.TLSv1_2
    cert, key = alternate_identity
    context.load_cert_chain(certfile=cert, keyfile=key, password=alt_key_password())
    return context


# ------------------------------- Four scenarios -------------------------------

def test_r53_01_missing_idc_certificate(settings, baseline):
    assert baseline.startswith(settings.download_origin)
    assert_client_certificate_tls_rejected(settings, verify_server_context(settings))


def test_r53_02_untrusted_client_ca(settings, baseline, untrusted_identity):
    assert baseline.startswith(settings.download_origin)
    context = verify_server_context(settings)
    context.load_cert_chain(certfile=untrusted_identity[0], keyfile=untrusted_identity[1])
    assert_client_certificate_tls_rejected(settings, context)


def test_r53_03_trusted_ca_but_not_allowlisted(settings, baseline, alternate_identity):
    context = alternate_ssl_context(settings, alternate_identity, for_download=False)
    with httpx.Client(
        verify=context, follow_redirects=False, trust_env=False,
        timeout=httpx.Timeout(15.0, read=30.0),
    ) as client:
        response = client.get(wado_url(settings, "A"), headers={"Accept": ACCEPT})
        assert response.status_code == 403, (
            "Expected HTTP 403 from IIG certificate allowlist; "
            f"got HTTP {response.status_code}"
        )


def test_r53_04_alternate_idc_cannot_redeem_grant(
    settings, authorized_iig, alternate_identity,
):
    # Issue grant using the legitimately authorized IDC and its original
    # signed IDC Binding. Never log grant or redirect URL.
    url, grant = issue_redirect(settings, authorized_iig, "A")
    alternate_context = alternate_ssl_context(settings, alternate_identity, for_download=True)
    with httpx.Client(
        verify=alternate_context, follow_redirects=False, trust_env=False,
        timeout=httpx.Timeout(15.0, read=30.0),
    ) as alternate:
        assert_http_error(
            alternate, url, {"Accept": ACCEPT, GRANT_HEADER: grant},
            status=403, detail="idc_certificate_mismatch",
        )

    # A failed certificate-binding check must not consume the grant.
    # Redeem immediately with the original IDC and validate DICOM payload.
    with httpx.Client(
        verify=tls_context(settings, for_download=True),
        follow_redirects=False, trust_env=False,
        timeout=httpx.Timeout(15.0, read=90.0),
    ) as authorized:
        consume_payload(authorized, url, grant=grant, min_bytes=settings.min_dicom_bytes)
