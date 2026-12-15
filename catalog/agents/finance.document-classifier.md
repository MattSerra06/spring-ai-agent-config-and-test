---
id: finance.document-classifier
kind: agent
name: Classification de documents
description: Identifie les factures, les devis et les autres documents.
icon: files
model: standard
mode: json
personalizable: false
skills: [finance.document-reading]
prompts: [shared.fidelity]
inputSchema:
  type: object
  properties:
    text:
      type: string
      minLength: 1
  required: [text]
  additionalProperties: false
outputSchema:
  type: object
  properties:
    documentType:
      type: string
      enum: [INVOICE, QUOTE, OTHER]
  required: [documentType]
  additionalProperties: false
scenarios:
  - name: Facture fournisseur
    input: {text: "Facture n° 302, montant dû 650 EUR"}
    expected: {documentType: INVOICE}
  - name: Devis à valider
    input: {text: "Devis n° 12 valable 30 jours"}
    expected: {documentType: QUOTE}
  - name: Courrier commercial
    input: {text: "Invitation à notre prochain salon"}
    expected: {documentType: OTHER}
---

Classe le document fourni dans le champ text selon sa fonction principale.

- INVOICE désigne une facture demandant un paiement.
- QUOTE désigne un devis ou une proposition tarifaire avant accord.
- OTHER couvre les autres cas et les documents ambigus.

Réponds uniquement par un objet JSON avec la clé documentType.
