# ADR-0007: Country-based tax and e-invoicing plug-ins

- Status: Proposed
- Date: 2026-12-02

## Context

Each tenant's country decides its tax rules and e-invoicing obligations:

- **Saudi Arabia**: 15% VAT. ZATCA e-invoicing (Fatoora): UBL 2.1 XML, cryptographic stamp,
  invoice hash chain, QR code; standard (B2B) invoices are **cleared** by ZATCA before they are
  issued to the buyer, simplified (B2C) invoices are **reported** within 24 hours.
- **India**: GST. Intra-state supply = CGST + SGST; inter-state = IGST (decided by place of
  supply); rates by HSN/SAC code. B2B e-invoices need an IRN and signed QR from the Invoice
  Registration Portal (IRP) when the tenant's turnover is above the GSTN threshold.

More countries will follow. Billing code must not change when one is added.

## Decision

1. Define two SPIs in billing-service (`com.furnistore.billing.tax.spi`):

   ```java
   public interface TaxEngine {
       CountryCode country();
       TaxQuote quote(TaxableDocument doc, TenantTaxProfile profile);   // lines, rates, rounding
       void validate(TaxableDocument doc, TenantTaxProfile profile);    // e.g. GSTIN, HSN required
   }

   public interface EInvoiceProvider {
       CountryCode country();
       boolean isRequired(Invoice invoice, TenantTaxProfile profile);   // thresholds, B2B/B2C
       EInvoiceSubmission prepare(Invoice invoice);                     // XML/JSON, hash, QR data
       EInvoiceResult submit(EInvoiceSubmission submission);            // clearance / reporting / IRN
       EInvoiceResult cancel(Invoice invoice, String reason);
   }
   ```

2. Each country is a **separate Gradle subproject** (`billing-tax-sa`, `billing-tax-in`) registered
   as Spring beans; a `TaxEngineRegistry` / `EInvoiceRegistry` picks the implementation from the
   tenant's `country` setting. A missing plug-in for a tenant's country fails onboarding, not
   invoicing.
3. Tax data lives in data, not code: rates, effective dates, HSN → rate tables, thresholds
   (e.g. India e-invoice turnover limit), registration numbers (VAT number, GSTIN, state code) are
   tables/settings with `valid_from`/`valid_to`. Rate changes are a data migration.
4. Catalog stores `tax_category` and `hsn_sac_code` per product/variant; billing snapshots them on
   each invoice line so later catalog edits do not change issued invoices.
5. E-invoice submission is asynchronous and durable: an `einvoice_submission` row per invoice with
   status (`PENDING`, `CLEARED`, `REPORTED`, `REJECTED`, `FAILED_RETRYING`), request/response
   payloads in object storage, retries with backoff, and an operator screen for rejections.
   For ZATCA clearance the invoice is not final until cleared; for reporting and IRN flows the
   invoice is issued and the submission follows.
6. Credentials (ZATCA CSID certificates and private keys, IRP API credentials) are stored per
   tenant in Secrets Manager / Vault, never in the database in clear text.
7. **Phase 1 builds**: the SPIs, the Saudi VAT `TaxEngine`, the India GST `TaxEngine`, QR
   generation for Saudi simplified invoices (TLV), and stub `EInvoiceProvider`s with recorded
   payloads. **Live** ZATCA and IRP integrations are a later step (sandbox first).

## Consequences

- Adding a country = new module + data, with its own tests; billing core is untouched.
- Each plug-in needs golden-file tests with official sample invoices (ZATCA SDK samples, GSTN
  sample JSON) to prove totals and XML/JSON match.
- Hash chaining (ZATCA) forces strict per-branch invoice ordering, which matches our gapless
  numbering design.

## Alternatives considered

- **Third-party tax/e-invoicing service (e.g. a GSP/ASP or e-invoicing SaaS)**: less work per
  country, ongoing cost and a data-residency question; can still be one `EInvoiceProvider`
  implementation later.
- **Country `if/else` inside billing**: fast to start, unmaintainable after the second country.
