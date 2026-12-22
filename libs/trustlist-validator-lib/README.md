# trustlist-validator-lib

Validates certificate chains against signed ETSI TS 119 602 PID or wallet providers lists in
JSON/JWS format, and standalone ETSI TS 119 612 Trusted Lists in XML format. ETSI TS 119 602 JSON
validation uses the EUDI ETSI 119 6x2 library, currently version `0.5.0-alpha.1`.

## ETSI TS 119 602 JSON

One validator instance checks one list. `TrustlistValidatorConfig` holds the list type, list URI
and certificate of the list signer. Configure the signing certificate independently of the
downloaded list. Do not take it from the list's JWS header: a valid signature alone does not
establish trust in the signer.

```java
X509Certificate listSigningCertificate = /* load the trusted certificate from configuration */;
URI listUri = URI.create("https://tillitsliste.eidas2sandkasse.dev/no_eidas2sandkasse_dev_wallet.jws");

try (TrustlistValidator validator = new TrustlistValidator(
        TrustlistValidatorConfig.of(TrustlistType.WALLET_PROVIDERS, listUri, listSigningCertificate))) {
    boolean trustedWalletProvider = validator.validate(attestationSignerCertificate, TrustlistService.ISSUANCE);
    boolean trustedStatusListSigner = validator.validate(statusListSignerCertificate, TrustlistService.REVOCATION);
}
```

`TrustlistValidatorConfig` has a single constructor, so application config can bind it directly from
configuration files. Use `TrustlistValidatorConfig.certificateFromPem(...)` to convert a PEM
certificate, for example in a Spring `Converter<String, X509Certificate>`:

```yaml
wallet-provider-lote:
  list-type: WALLET_PROVIDERS
  uri: https://tillitsliste.eidas2sandkasse.dev/no_eidas2sandkasse_dev_wallet.jws
  cache-enabled: true
  list-signing-certificate: |
    -----BEGIN CERTIFICATE-----
    ...
    -----END CERTIFICATE-----
```

`TrustlistService` selects which services in the list are used as trust anchors: `ISSUANCE` for
signers of PIDs or wallet attestations, `REVOCATION` for signers of revocation information such as
status lists.

## ETSI TS 119 612 XML

`Trustlist612Config` and `Etsi612Client` validate a standalone signed Trusted List. The signing
certificate is configured independently of the downloaded list. This client supports EAA issuance
services with recognised status:

```java
Trustlist612Config config = new Trustlist612Config(
        URI.create("https://example.test/trusted-list.xml"),
        listSigningCertificate,
        null,
        null);

try (Etsi612Client validator = new Etsi612Client(config)) {
    boolean trusted = validator.validate(certificateChain, TrustlistService.ISSUANCE);
}
```

The client rejects redirects, bounds XML downloads to 32 MiB, checks the XML signature against the
configured signer, validates the Trusted List schema and freshness, and uses the shared certificate
chain validation implementation. Only `TrustlistService.ISSUANCE` is supported for 612 lists.
This API validates a standalone list; LOTL discovery and synchronization are not implemented here.

## Results and limitations

A `false` result means the certificate chain was not trusted. Invalid configuration, malformed or
unavailable lists, signature failures and indeterminate validation errors are reported as
exceptions. Close clients when they are no longer needed.

For 602, the library accepts compact signed JWS containing a JSON LoTE over HTTPS without redirects.
The caller must choose a trusted list URL and signing certificate. It checks the configured list
type and status determination approach, rejects explicit service statuses and pointers, and only
uses certificates from the requested service type. Other 602 profiles are not implemented.

For 612, the configured list is checked for its issue and next-update times; list sequence numbers
are not persisted and rollback to an older still-valid list is not prevented. Neither list client
adds trust in the list signer from the downloaded document.

A listed certificate is directly trusted by exact DER match after its validity period is checked.
Direct trust does not perform certificate revocation checks or enforce the full ETSI PID certificate
profile. For a listed CA, PKIX validation uses the JDK's default revocation checking. An undetermined
revocation status is an error.

## Tests

Run `mvn -f libs/trustlist-validator-lib/pom.xml test` with Java 25 and Maven.
