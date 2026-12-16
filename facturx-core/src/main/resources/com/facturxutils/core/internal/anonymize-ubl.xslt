<?xml version="1.0" encoding="UTF-8"?>
<!--
  Fakt-utils overrides for the ph-redact UBL stylesheet (Apache-2.0, imported below).
  Everything not overridden here is replaced exactly as ph-redact does it.
-->
<xsl:stylesheet version="1.0"
  xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
  xmlns:cac="urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2"
  xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">

  <xsl:import href="ubl-anonymize.xslt" />

  <xsl:template match="cac:PartyTaxScheme/cbc:CompanyID">
    <xsl:copy>
      <xsl:apply-templates select="@*" />
      <!-- BR-CO-09: a VAT identifier starts with the ISO 3166-1 country code; keep it, so the copy
           does not fail a rule the original passed. -->
      <xsl:variable name="original" select="normalize-space(.)" />
      <xsl:variable name="country" select="substring($original, 1, 2)" />
      <xsl:if test="string-length($original) &gt; 2 and string-length(translate($country, 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', '')) = 0">
        <xsl:value-of select="$country" />
      </xsl:if>
      <xsl:value-of select="concat($prefix-upper, '-TAX-ID')" />
    </xsl:copy>
  </xsl:template>
</xsl:stylesheet>
