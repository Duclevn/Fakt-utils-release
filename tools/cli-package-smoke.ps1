[CmdletBinding()]
param(
    [Parameter(Mandatory = $true, Position = 0)]
    [string] $JarPath
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$resolvedJar = [System.IO.Path]::GetFullPath($JarPath)
if (-not [System.IO.File]::Exists($resolvedJar)) {
    throw "The CLI JAR or universal JAR was not found: $resolvedJar"
}

$java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\java.exe' } else {
    (Get-Command java.exe -ErrorAction Stop).Source
}
if (-not (Test-Path -LiteralPath $java)) {
    throw "Java executable was not found: $java"
}
$releaseFile = Join-Path (Split-Path -Parent (Split-Path -Parent $java)) 'release'
if (-not (Test-Path -LiteralPath $releaseFile) -or
    (Get-Content -Raw -LiteralPath $releaseFile) -notmatch 'JAVA_VERSION="25\.') {
    throw "The packaged CLI smoke requires JDK 25: $java"
}

$root = Join-Path ([System.IO.Path]::GetTempPath()) ('peppol-utils-cli-smoke-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $root | Out-Null
try {
    $ciiPath = Join-Path $root 'synthetic-cii.xml'
    $ciiXml = @'
<?xml version="1.0" encoding="UTF-8"?>
<rsm:CrossIndustryInvoice
    xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"
    xmlns:ram="urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100"
    xmlns:udt="urn:un:unece:uncefact:data:standard:UnqualifiedDataType:100">
  <rsm:ExchangedDocumentContext>
    <ram:GuidelineSpecifiedDocumentContextParameter>
      <ram:ID>urn:cen.eu:en16931:2017</ram:ID>
    </ram:GuidelineSpecifiedDocumentContextParameter>
  </rsm:ExchangedDocumentContext>
  <rsm:ExchangedDocument>
    <ram:ID>CLI-PACKAGE-SMOKE</ram:ID>
    <ram:TypeCode>380</ram:TypeCode>
    <ram:IssueDateTime><udt:DateTimeString format="102">20260101</udt:DateTimeString></ram:IssueDateTime>
  </rsm:ExchangedDocument>
  <rsm:SupplyChainTradeTransaction>
    <ram:IncludedSupplyChainTradeLineItem>
      <ram:AssociatedDocumentLineDocument><ram:LineID>1</ram:LineID></ram:AssociatedDocumentLineDocument>
      <ram:SpecifiedTradeProduct><ram:Name>Consulting service</ram:Name></ram:SpecifiedTradeProduct>
      <ram:SpecifiedLineTradeAgreement>
        <ram:GrossPriceProductTradePrice><ram:ChargeAmount>100.00</ram:ChargeAmount></ram:GrossPriceProductTradePrice>
        <ram:NetPriceProductTradePrice><ram:ChargeAmount>100.00</ram:ChargeAmount></ram:NetPriceProductTradePrice>
      </ram:SpecifiedLineTradeAgreement>
      <ram:SpecifiedLineTradeDelivery><ram:BilledQuantity unitCode="C62">1</ram:BilledQuantity></ram:SpecifiedLineTradeDelivery>
      <ram:SpecifiedLineTradeSettlement>
        <ram:ApplicableTradeTax><ram:TypeCode>VAT</ram:TypeCode><ram:CategoryCode>S</ram:CategoryCode><ram:RateApplicablePercent>20.00</ram:RateApplicablePercent></ram:ApplicableTradeTax>
        <ram:SpecifiedTradeSettlementLineMonetarySummation><ram:LineTotalAmount>100.00</ram:LineTotalAmount></ram:SpecifiedTradeSettlementLineMonetarySummation>
      </ram:SpecifiedLineTradeSettlement>
    </ram:IncludedSupplyChainTradeLineItem>
    <ram:ApplicableHeaderTradeAgreement>
      <ram:SellerTradeParty><ram:ID>SELLER</ram:ID><ram:Name>Synthetic seller</ram:Name><ram:PostalTradeAddress><ram:PostcodeCode>10000</ram:PostcodeCode><ram:LineOne>Seller Street 1</ram:LineOne><ram:CityName>Berlin</ram:CityName><ram:CountryID>DE</ram:CountryID></ram:PostalTradeAddress><ram:SpecifiedTaxRegistration><ram:ID schemeID="VA">DE123456789</ram:ID></ram:SpecifiedTaxRegistration></ram:SellerTradeParty>
      <ram:BuyerTradeParty><ram:ID>BUYER</ram:ID><ram:Name>Synthetic buyer</ram:Name><ram:PostalTradeAddress><ram:PostcodeCode>75001</ram:PostcodeCode><ram:LineOne>Buyer Street 2</ram:LineOne><ram:CityName>Paris</ram:CityName><ram:CountryID>FR</ram:CountryID></ram:PostalTradeAddress></ram:BuyerTradeParty>
    </ram:ApplicableHeaderTradeAgreement>
    <ram:ApplicableHeaderTradeDelivery>
      <ram:ActualDeliverySupplyChainEvent><ram:OccurrenceDateTime><udt:DateTimeString format="102">20260101</udt:DateTimeString></ram:OccurrenceDateTime></ram:ActualDeliverySupplyChainEvent>
    </ram:ApplicableHeaderTradeDelivery>
    <ram:ApplicableHeaderTradeSettlement>
      <ram:InvoiceCurrencyCode>EUR</ram:InvoiceCurrencyCode>
      <ram:ApplicableTradeTax><ram:CalculatedAmount>20.00</ram:CalculatedAmount><ram:TypeCode>VAT</ram:TypeCode><ram:BasisAmount>100.00</ram:BasisAmount><ram:CategoryCode>S</ram:CategoryCode><ram:RateApplicablePercent>20.00</ram:RateApplicablePercent></ram:ApplicableTradeTax>
      <ram:SpecifiedTradeSettlementHeaderMonetarySummation>
        <ram:LineTotalAmount>100.00</ram:LineTotalAmount>
        <ram:TaxBasisTotalAmount>100.00</ram:TaxBasisTotalAmount>
        <ram:TaxTotalAmount currencyID="EUR">20.00</ram:TaxTotalAmount>
        <ram:GrandTotalAmount>120.00</ram:GrandTotalAmount>
        <ram:DuePayableAmount>120.00</ram:DuePayableAmount>
      </ram:SpecifiedTradeSettlementHeaderMonetarySummation>
    </ram:ApplicableHeaderTradeSettlement>
  </rsm:SupplyChainTradeTransaction>
</rsm:CrossIndustryInvoice>
'@
    $ciiXml | Set-Content -LiteralPath $ciiPath -Encoding utf8

    $ublPath = Join-Path $root 'synthetic-ubl.xml'
    @'
<?xml version="1.0" encoding="UTF-8"?>
<Invoice
    xmlns="urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"
    xmlns:cac="urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2"
    xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
  <cbc:CustomizationID>urn:cen.eu:en16931:2017</cbc:CustomizationID>
  <cbc:ProfileID>urn:fdc:peppol.eu:2017:poacc:billing:01:1.0</cbc:ProfileID>
  <cbc:ID>CLI-PACKAGE-UBL</cbc:ID>
  <cbc:IssueDate>2026-01-01</cbc:IssueDate>
  <cbc:InvoiceTypeCode>380</cbc:InvoiceTypeCode>
  <cbc:DocumentCurrencyCode>EUR</cbc:DocumentCurrencyCode>
  <cac:AccountingSupplierParty><cac:Party><cac:PartyName><cbc:Name>Synthetic seller</cbc:Name></cac:PartyName></cac:Party></cac:AccountingSupplierParty>
  <cac:AccountingCustomerParty><cac:Party><cac:PartyName><cbc:Name>Synthetic buyer</cbc:Name></cac:PartyName></cac:Party></cac:AccountingCustomerParty>
  <cac:TaxTotal><cbc:TaxAmount currencyID="EUR">0.00</cbc:TaxAmount></cac:TaxTotal>
  <cac:LegalMonetaryTotal><cbc:PayableAmount currencyID="EUR">0.00</cbc:PayableAmount></cac:LegalMonetaryTotal>
  <cac:InvoiceLine>
    <cbc:ID>1</cbc:ID>
    <cbc:InvoicedQuantity unitCode="C62">1</cbc:InvoicedQuantity>
    <cbc:LineExtensionAmount currencyID="EUR">0.00</cbc:LineExtensionAmount>
    <cac:Item><cbc:Name>Service</cbc:Name><cac:ClassifiedTaxCategory><cbc:ID>S</cbc:ID><cbc:Percent>20</cbc:Percent><cac:TaxScheme><cbc:ID>VAT</cbc:ID></cac:TaxScheme></cac:ClassifiedTaxCategory></cac:Item>
    <cac:Price><cbc:PriceAmount currencyID="EUR">0.00</cbc:PriceAmount></cac:Price>
  </cac:InvoiceLine>
</Invoice>
'@ | Set-Content -LiteralPath $ublPath -Encoding utf8

    $inspectError = Join-Path $root 'inspect.err'
    $inspect = (& $java -jar $resolvedJar inspect $ciiPath 2>$inspectError | Out-String).Trim()
    if ($LASTEXITCODE -ne 0) {
        throw "Packaged CLI inspect failed: $(Get-Content -Raw -LiteralPath $inspectError)"
    }
    $inspectJson = $inspect | ConvertFrom-Json
    if ([string]$inspectJson.invoiceId -ne 'CLI-PACKAGE-SMOKE' -or
        [string]$inspectJson.type -ne 'XML') {
        throw "Packaged CLI inspect returned unexpected JSON: $inspect"
    }

    $validatePaths = @($ciiPath, $ublPath)
    $validateJsons = @()
    foreach ($path in $validatePaths) {
        $name = [IO.Path]::GetFileNameWithoutExtension($path)
        $validateError = Join-Path $root ($name + '.validate.err')
        $validate = (& $java -jar $resolvedJar validate $path 2>$validateError | Out-String).Trim()
        if ($LASTEXITCODE -ne 0) {
            throw "Packaged CLI validate failed for ${path}: $(Get-Content -Raw -LiteralPath $validateError)"
        }
        $validateJson = $validate | ConvertFrom-Json
        foreach ($field in @('fatalCount', 'errorCount', 'warningCount', 'blockingCount')) {
            if ($null -eq $validateJson.PSObject.Properties[$field]) {
                throw "Packaged CLI validate omitted ${field} for ${path}: $validate"
            }
        }
        $validateJsons += $validateJson
    }
    foreach ($path in $validatePaths) {
        $name = [IO.Path]::GetFileNameWithoutExtension($path)
        $validateError = Join-Path $root ($name + '.validate.err')
        if ((Test-Path -LiteralPath $validateError) -and (Get-Content -Raw -LiteralPath $validateError)) {
            throw "Packaged CLI validate emitted unexpected stderr for $path."
        }
    }

    $saveErrors = @()
    foreach ($path in @($ciiPath)) {
        $name = [IO.Path]::GetFileNameWithoutExtension($path)
        $edited = Join-Path $root ($name + '-edited.xml')
        Copy-Item -LiteralPath $path -Destination $edited
        $saveError = Join-Path $root ($name + '.save.err')
        $save = (& $java -jar $resolvedJar save $path $edited 2>$saveError | Out-String).Trim()
        if ($LASTEXITCODE -ne 0) {
            throw "Packaged CLI save failed for ${path}: $(Get-Content -Raw -LiteralPath $saveError)"
        }
        $saveJson = $save | ConvertFrom-Json
        if ([string]::IsNullOrWhiteSpace([string]$saveJson.wrote)) {
            throw "Packaged CLI save omitted wrote for ${path}: $save"
        }
        $saveErrors += $saveError
    }
    if ((Test-Path -LiteralPath $inspectError) -and (Get-Content -Raw -LiteralPath $inspectError)) {
        throw 'Packaged CLI smoke emitted unexpected stderr.'
    }
    foreach ($saveError in $saveErrors) {
        if ((Test-Path -LiteralPath $saveError) -and (Get-Content -Raw -LiteralPath $saveError)) {
            throw 'Packaged CLI save emitted unexpected stderr.'
        }
    }
    Write-Host "Packaged CLI smoke passed: CII inspect/save and CII/UBL validation ($resolvedJar)"
} finally {
    if (Test-Path -LiteralPath $root) {
        Remove-Item -LiteralPath $root -Recurse -Force -ErrorAction SilentlyContinue
    }
}
