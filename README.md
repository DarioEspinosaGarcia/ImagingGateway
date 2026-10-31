# ImagingGateway

## 1. Overview
Descripción de la PoC y su relación con XC-WADO.

## 2. Architecture
IDC -> IIG -> IRG -> DICOM Proxy -> PACS/VNA

## 3. Supported transactions
- RAD-160: XC-WADO Retrieve
- RAD-107: WADO-RS Retrieve
- RAD-1XY: Redirected Gateway Bypass Retrieve

## 4. Retrieval workflows
- Conventional retrieval
- Type A addressing
- Type B addressing
- Conventional HTTP redirects
- Gateway Bypass

## 5. Security architecture
- Incoming mTLS at IIG
- Incoming mTLS at IRG
- Outbound mTLS
- IDC Binding assertion
- Certificate fingerprint allowlists
- Redirect validation

## 6. Certificate management
- External certificates
- Expected certificate locations
- Trusted CAs
- Certificate rotation

## 7. Configuration
- application.yml
- iig-routing.yml
- irg-routing.yml
- docker-compose.yml

## 8. Deployment
- Prerequisites
- Docker networks
- Container startup
- Log verification

## 9. Testing
- Unit tests
- Type A regression
- Type B regression
- D4-REG-03

## 10. Limitations and future work
- PoC scope
- CP-575 work in progress
- Security and audit limitations
- Security and audit limitations