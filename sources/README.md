# Source documents

The original files that the plugins' regulation corpora and requirements are built from, exactly as the
owner downloaded them (byte for byte; checksums below). mass.gov refuses automated downloads, so every
file was downloaded by hand. Nothing here is read at build or run time: the plugins use the Markdown
corpora derived from these files.

This folder is self-contained so that it can move to its own documents repository later.

- `daycare-ma/`: Massachusetts EEC regulations, downloaded 2026-12-01. Converted by
  `tools/corpus/build-daycare.sh sources/daycare-ma <work-dir>` into
  `plugin-daycare-ma/src/main/resources/daycare-ma/corpus/`. On 2026-12-03 a rebuild from these files (plus the
  uncommitted Westlaw file, see below) gave the committed corpus unchanged (every file `added 0`,
  `unexplained 0`, no git diff).
- `onboarding-ma/`: USCIS, IRS, DOR and DFML documents, downloaded 2026-12-02. Converted by
  `tools/corpus/build-onboarding.sh sources/onboarding-ma <work-dir>` into verbatim excerpts in
  `plugin-onboarding-ma/src/main/resources/onboarding-ma/corpus/` (passages listed in `tools/corpus/onboarding-passages.json`). The three mass.gov web pages were
  saved with the browser's "Print → Save as PDF"; each page carries its print date and URL in its header.

All files are public government documents. They are reference material, not legal advice.

## daycare-ma

| File | Document | Corpus file | Used for | SHA-256 | Bytes |
|---|---|---|---|---|---|
| family-group-school-age-child-care-programs-606-cmr-7.pdf | 606 CMR 7.00, Family, Group and School Age Child Care Programs (Mass. Register #1459, 12/24/21) | eec-606-cmr-7.md | DC-01 to DC-05 (D11) | `2588173c14634e1a8185ddaf9150b11ac2669e95dbe48cf8e93f37303832f049` | 385439 |
| 2026.04.30 Residential programs serving children and teen parents (606 CMR 3).pdf | 606 CMR 3.00, Residential programs (dated 2026-04-30) | eec-606-cmr-3.md | retrieval neighbor | `b38846cd389fa653b8a150ae1c6f666d9ece408b5796e0b238b708d92453f8cc` | 565570 |
| 606 CMR 5.00 Adoption & Placement Regs Effective Mar 9 2018.pdf | 606 CMR 5.00, Adoption and placement | eec-606-cmr-5.md | retrieval neighbor | `7386a8a366fb17e4514fc1344da8578f4b646aa34d874e018828ddef28ff418a` | 447465 |
| 606 CMR 10 Child Care Financial Assistance 1-1-26.pdf | 606 CMR 10.00, Child care financial assistance (unofficial courtesy copy, effective 2026-01-01) | eec-606-cmr-10.md | retrieval neighbor | `378157e4b4f6470fa5c203270071b3c45b8dd28f4d67015ce5d7fc13d35d651c` | 497974 |
| Chapter 14.00 Criminal Offender and Other Background Record Checks.pdf (**not committed**, see below) | 606 CMR 14.00, Background record checks (Westlaw export, current through Mass. Register No. 1467, 2022-04-15) | eec-606-cmr-14.md | retrieval neighbor | `daf8fb271089930a9aa78c4cb9fdf37c0b53b14179fcbbabe573e07fec41395d` | 454145 |
| 606cmr15.pdf | 606 CMR 15.00, Early Education and Out of School Time Capital Fund Program | eec-606-cmr-15.md | retrieval neighbor | `70438e6b19ec00cda27fdec3ada149c04bac11e419804b8ea3f387dba8fecb57` | 116643 |
| 102cmr1.pdf | 102 CMR 1.00, Enforcement standards and definitions for licensure or approval | occs-102-cmr-1.md | retrieval neighbor | `79a21bc4923155767f0d485eca5ccc09a3ba6ae142114e5b674042662cdfd744` | 170877 |
| residential-regulations-amend (1).docx | An older version of 606 CMR 3.00 | not used | kept as downloaded; two versions of one regulation would conflict | `208518bd16de8593e65b3e74b90f28b58b87feb2f9850a31faabab8e8ee19bb8` | 70514 |

## onboarding-ma

| File | Document | Source URL | Used for | SHA-256 | Bytes |
|---|---|---|---|---|---|
| i-9instr.pdf | Instructions for Form I-9, Employment Eligibility Verification (USCIS, edition 01/20/25, 8 pages) | https://www.uscis.gov/sites/default/files/document/forms/i-9instr.pdf | OB-01 (Section 1 by the first day of employment), OB-02 (Section 2 within three business days after the first day; by the first day for a hire of fewer than three business days), OB-07 | `c66c3818fbecbfb87b5f0560f4dfd4086905daf72ca29dba15ce4c8d49dc4ca3` | 297017 |
| fw4.pdf | 2026 Form W-4, Employee's Withholding Certificate (IRS) | https://www.irs.gov/pub/irs-pdf/fw4.pdf | OB-03 ("This form is not valid unless you sign it.") | `92444d8856ce55d9e25dca8b6d1420634fc68b11e1ab1f760916ea29ddd312b2` | 208845 |
| dor-withholding-form-m-4.pdf | Form M-4, Massachusetts Employee's Withholding Exemption Certificate (DOR, Rev. 3/24) | https://www.mass.gov/doc/form-m-4-massachusetts-employees-withholding-exemption-certificate/download | OB-04 (signature and date lines; no nonresident-alien variant, D12) | `7c070a908342c958d48d74cc92ba55b87b71a2971eee696e54b6647ac319d580` | 103400 |
| dor-withholding-tax-guide.pdf | Withholding Tax Guide (DOR web page, printed 2026-12-02) | https://www.mass.gov/info-details/withholding-tax-guide | OB-04 ("New employees are expected to complete both Form W-4 and Form M-4"; nonresident employees) | `4c95a7f5a76be7e7d8944fb7d7f997f0e65dd62da6cccb12af470670e4a5ad0f` | 235597 |
| dor-report-new-hires.pdf | Report new hires (DOR web page, printed 2026-12-02) | https://www.mass.gov/how-to/report-new-hires | OB-06 (report within 14 days of the first day of work) | `f83ba14d59da58ef5ae9361fab8b1e23a32953ba2943cd481c4cf7e0aad0d507` | 156873 |
| dfml-informing-your-workforce-pfml.pdf | Informing your workforce about PFML (DFML web page, printed 2026-12-02) | https://www.mass.gov/info-details/informing-your-workforce-about-paid-family-and-medical-leave | OB-05 (notice within 30 days of hire; the employee accepts or declines receipt; a signed form, or the employer shows its effort) | `8dd35e515f5a3d13fd9a08e1f5e665850e5cbea25be42e8f9a6a4a74eee2b9ed` | 147648 |
| uscis-m-274-handbook.html | Handbook for Employers M-274 (USCIS, full-book HTML export, saved 2026-12-03 with curl) | https://www.uscis.gov/book/export/html/59502 | OB-02 ("within three business days from the date of hire ... if the employee begins employment on Monday, you must complete Section 2 by Thursday"; Sections 1 and 2 by the first day when employment lasts less than three business days). It defines no "business day" and lists no holidays, so business days stay Monday to Friday (DECISIONS) | `bdc2dead16a8940c789ae1d8226886a3c50bfab21e9388b10b84bc812fc71c3b` | 352728 |

The Form M-4 was downloaded twice with identical bytes; one copy is kept. The three printed mass.gov pages were
renamed from their browser titles (which contain `|`, not allowed in Windows file names): "Withholding Tax Guide |
Mass.gov.pdf", "Report New Hires | Mass.gov.pdf" and "Informing your workforce about Paid Family and Medical Leave |
Mass.gov.pdf". The bytes are unchanged.

## Not committed

`daycare-ma/Chapter 14.00 Criminal Offender and Other Background Record Checks.pdf` is a Westlaw export, and this
repository is public; the export's own terms may not allow redistribution. Its checksum is listed above, and the
file name is git-ignored. The regulation text itself is public, and the derived corpus (`eec-606-cmr-14.md`) is
committed. To rebuild the daycare corpus, copy the owner's local copy into `daycare-ma/` first, or replace it
with the official 606 CMR 14.00 from mass.gov (then the corpus file and its checksum change).
