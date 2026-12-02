# ADR-0006: Money handling

- Status: Proposed
- Date: 2026-12-02

## Context

Invoices, taxes, payments and stock valuation must be exact and must match what tax authorities
(ZATCA, GSTN) compute. Floating point causes rounding drift. Tenants work in different currencies
(SAR, INR, more later), and tax rules define where rounding happens.

## Decision

1. **Java**: a `Money` value object (record) in platform-commons:
   `Money(BigDecimal amount, Currency currency)`; arithmetic only between equal currencies; no
   `double`/`float` anywhere near money. Quantities use `BigDecimal` too (some items sell by metre
   or square metre, e.g. fabric).
2. **Database**: `numeric(19,4)` for amounts and unit prices, `char(3)` ISO 4217 currency next to
   every amount column that is not obviously tenant-currency. Quantities `numeric(19,4)`.
   Rates (tax %, discount %) `numeric(9,6)`.
3. **Wire format**: `{"amount": "1499.5000", "currency": "SAR"}` with `amount` as a **string** so
   JavaScript and Dart clients do not lose precision. OpenAPI schema `Money` defined once.
4. **Precision and rounding**:
   - Store and calculate intermediate values at 4 decimals.
   - Round to the currency's minor unit (SAR 2, INR 2, later KWD 3, JPY 0) at the points the
     country plug-in defines. Default: **per line** for tax, `RoundingMode.HALF_UP`; invoice totals
     are the sum of rounded lines. The `TaxEngine` plug-in owns the rule (ADR-0007), so a country
     with invoice-level rounding can differ.
   - Cash rounding (e.g. to 0.05) is a separate, explicit "rounding adjustment" line, never hidden.
5. **Currency per tenant**: Phase 1 is single-currency per tenant (the tenant's country currency).
   Supplier invoices in a foreign currency are stored with original currency, the exchange rate
   used and the converted amount; no live FX feed in Phase 1.
6. **Stock valuation**: per-unit cost on each serialized `stock_item` (landed cost from GRN);
   moving weighted average for quantity-tracked items. Cost is never edited, only adjusted by
   ledger entries.
7. Money and quantity JSON (de)serialization and JPA converters live in platform-commons; ArchUnit
   forbids `double`/`float` fields in `domain` packages.

## Consequences

- Exact, auditable amounts that reconcile with tax authority rounding.
- Slightly more verbose code (`Money.add`, explicit rounding calls).
- Clients must parse amounts from strings (generated clients handle this through the schema).

## Alternatives considered

- **Minor units as `long`** (cents/halalas): fast and exact, but awkward for 4-decimal unit prices
  and currencies with 3 decimals, and easy to mix up units.
- **JSR 354 (Moneta)**: complete API, but a heavy dependency for what we use; we can adopt it
  later behind the same `Money` type.
