# trustlist-validator-lib

Validates a certificate or certificate chain against a signed ETSI TS 119 602 PID providers list or
wallet providers list in JSON/JWS or XML format.
The implementation uses the EUDI ETSI 119 6x2 library, currently version `0.5.0-alpha.1`.

## Usage

One validator instance checks one list. `TrustlistValidatorConfig` holds the list type, the list URI
the format, and the certificate of the list signer. Configure the signing certificate independently
of the downloaded list. Do not take it from the list itself: a valid signature alone does not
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

`TrustlistValidatorConfig` can be bound directly from application configuration. `format` defaults to
`JSON` when omitted; set it to `XML` for a signed XML list. Use
`TrustlistValidatorConfig.certificateFromPem(...)` to convert a PEM certificate,
for example in a Spring `Converter<String, X509Certificate>`:

```yaml
wallet-provider-lote:
  list-type: WALLET_PROVIDERS
  uri: https://tillitsliste.eidas2sandkasse.dev/no_eidas2sandkasse_dev_wallet.jws
  format: JSON
  cache-enabled: true
  list-signing-certificate: |
    -----BEGIN CERTIFICATE-----
    ...
    -----END CERTIFICATE-----
```

For an XML list, set `format: XML` and provide its own HTTPS URI and independently trusted signing
certificate. In Java, use the seven-argument `TrustlistValidatorConfig` constructor with
`TrustlistFormat.XML`. The existing six-argument constructor and `of(...)` factory default to JSON.

`TrustlistService` selects which services in the list are used as trust anchors: `ISSUANCE` for
signers of PIDs or wallet attestations, `REVOCATION` for signers of revocation information such as
status lists.

A `false` result means the certificate was not trusted. Invalid or missing configuration and
arguments, and loading, signature, format and other indeterminate errors, throw
`TrustlistException`. Close the validator when it is no longer needed.

`TrustlistValidatorConfig` also controls connection and total request timeouts (default 3 and
5 seconds when `null`) and HTTP caching. Caching follows response cache headers; cached responses
are checked again for signature and expiration on every validation. List expiration is strict.

## Scope and limitations

- Accepts compact signed JWS containing a 119 602 JSON LoTE or a signed ETSI 119 602 XML LoTE
  over HTTPS without redirects. XML downloads are limited to 32 MiB. The caller must choose a
  trusted list URL and signing certificate.
- XML is verified and parsed by this library; the EUDI library does not natively parse 602 XML.
  The EUDI library converts supported X.509 identities to trust anchors and validates certificate
  chains. A nonstandard Webuild XML root is supported as a separate compatibility case.
- Checks the list type and status determination approach for the configured `TrustlistType`,
  and rejects lists with explicit service statuses or pointers to other lists. Only the
  certificates of the requested `TrustlistService` are used as trust anchors.
  XML service history, critical extensions and non-certificate digital identities are unsupported.
  Other 602 profiles and 612 lists are not exposed by `TrustlistValidator`.
- Checks the list signature, issue time and `NextUpdate`; it does not persist sequence numbers
  or protect against replay of an older, still-valid signed list.
- A listed certificate is directly trusted by exact DER match after its validity period is
  checked. Direct trust does not perform certificate revocation checks or enforce the full ETSI
  PID certificate profile. For a listed CA, PKIX validation uses the JDK's default revocation
  checking. An undetermined revocation status is an error.
- The verifier and OAuth applications use published versions of this library; deploying these
  changes requires a new library release and an application dependency update.

## Tests

Run `mvn -f libs/trustlist-validator-lib/pom.xml test` with Java 25 and Maven.
