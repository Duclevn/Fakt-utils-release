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

  <!--
    United Arab Emirates (Peppol PINT AE). Its rules fix the form of tax numbers, electronic addresses and
    emirates, so a copy gets placeholders of that form and does not fail a rule the original passed. A value in
    any other form is replaced as in every other invoice. XmlAnonymizationSupport.UAE_NUMBERS lists the numbers.
  -->
  <xsl:variable name="specification" select="normalize-space(/*/cbc:CustomizationID)" />
  <xsl:variable name="uae" select="starts-with($specification, 'urn:peppol:pint:')
    and substring-after($specification, '@') = 'ae-1'" />

  <xsl:template match="cac:PartyTaxScheme/cbc:CompanyID">
    <xsl:variable name="original" select="normalize-space(.)" />
    <xsl:copy>
      <xsl:apply-templates select="@*" />
      <xsl:choose>
        <xsl:when test="$uae and string-length($original) = 15 and translate($original, '0123456789', '') = ''">
          <xsl:text>100000000000003</xsl:text>
        </xsl:when>
        <!-- The tax identification number without VAT registration (ibr-148-ae). -->
        <xsl:when test="$uae and string-length($original) = 10 and translate($original, '0123456789', '') = ''">
          <xsl:text>1000000000</xsl:text>
        </xsl:when>
        <xsl:otherwise>
          <!-- BR-CO-09: a VAT identifier starts with the ISO 3166-1 country code; keep it, so the copy
               does not fail a rule the original passed. -->
          <xsl:variable name="country" select="substring($original, 1, 2)" />
          <xsl:if test="string-length($original) &gt; 2 and string-length(translate($country, 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', '')) = 0">
            <xsl:value-of select="$country" />
          </xsl:if>
          <xsl:value-of select="concat($prefix-upper, '-TAX-ID')" />
        </xsl:otherwise>
      </xsl:choose>
    </xsl:copy>
  </xsl:template>

  <!-- UAE: the tax number of a principal or beneficiary, which must differ from the seller's (ibr-176-ae). -->
  <xsl:template match="cac:PartyIdentification/cbc:ID">
    <xsl:variable name="original" select="normalize-space(.)" />
    <xsl:choose>
      <xsl:when test="$uae and string-length($original) = 15 and translate($original, '0123456789', '') = ''">
        <xsl:copy>
          <xsl:apply-templates select="@*" />
          <xsl:text>100000000000103</xsl:text>
        </xsl:copy>
      </xsl:when>
      <xsl:otherwise>
        <xsl:apply-imports />
      </xsl:otherwise>
    </xsl:choose>
  </xsl:template>

  <!-- UAE: ten digits. The addresses that start with 99 are the same for everyone and select rules. -->
  <xsl:template match="cbc:EndpointID">
    <xsl:variable name="original" select="normalize-space(.)" />
    <xsl:choose>
      <xsl:when test="$uae and @schemeID = '0235' and string-length($original) = 10
          and translate($original, '0123456789', '') = ''">
        <xsl:copy>
          <xsl:apply-templates select="@*" />
          <xsl:choose>
            <xsl:when test="$original = '9900000097' or $original = '9900000098' or $original = '9900000099'">
              <xsl:value-of select="$original" />
            </xsl:when>
            <xsl:otherwise>
              <xsl:text>1000000000</xsl:text>
            </xsl:otherwise>
          </xsl:choose>
        </xsl:copy>
      </xsl:when>
      <xsl:otherwise>
        <xsl:apply-imports />
      </xsl:otherwise>
    </xsl:choose>
  </xsl:template>

  <!-- UAE: the code of an emirate, always the same one (ibr-128-ae). -->
  <xsl:template match="cbc:CountrySubentity">
    <xsl:choose>
      <xsl:when test="$uae and normalize-space(../cac:Country/cbc:IdentificationCode) = 'AE'">
        <xsl:copy>
          <xsl:apply-templates select="@*" />
          <xsl:text>AUH</xsl:text>
        </xsl:copy>
      </xsl:when>
      <xsl:otherwise>
        <xsl:apply-imports />
      </xsl:otherwise>
    </xsl:choose>
  </xsl:template>

  <!-- PINT: the payee is somebody else than the seller (ibr-017), by name and by registration. -->
  <xsl:template match="cac:PayeeParty/cac:PartyName/cbc:Name">
    <xsl:choose>
      <xsl:when test="$uae">
        <xsl:copy>
          <xsl:apply-templates select="@*" />
          <xsl:value-of select="concat($prefix-text, ' Payee')" />
        </xsl:copy>
      </xsl:when>
      <xsl:otherwise>
        <xsl:apply-imports />
      </xsl:otherwise>
    </xsl:choose>
  </xsl:template>

  <xsl:template match="cac:PayeeParty/cac:PartyLegalEntity/cbc:CompanyID">
    <xsl:choose>
      <xsl:when test="$uae">
        <xsl:copy>
          <xsl:apply-templates select="@*" />
          <xsl:value-of select="concat($prefix-upper, '-PAYEE-COMPANY-ID')" />
        </xsl:copy>
      </xsl:when>
      <xsl:otherwise>
        <xsl:apply-imports />
      </xsl:otherwise>
    </xsl:choose>
  </xsl:template>
</xsl:stylesheet>
