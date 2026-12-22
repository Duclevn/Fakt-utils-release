package com.facturxutils.desktop;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * English fallback names of the ISO 3166-1 alpha-2 country codes, for the Country filter of the Peppol code
 * lists: a user reads "DE - Germany" where the list publishes only "DE". The codes are those of
 * the ISO 3166 list (the same as iban.com/country-codes) with their common English short names,
 * plus XK for Kosovo, which has no ISO code but is used in practice. A code that is not in the table
 * (the lists' own "international", or a code added by a later release) is shown as it is.
 */
final class CountryNames {
    private static final String TABLE = """
            AD=Andorra
            AE=United Arab Emirates
            AF=Afghanistan
            AG=Antigua and Barbuda
            AI=Anguilla
            AL=Albania
            AM=Armenia
            AO=Angola
            AQ=Antarctica
            AR=Argentina
            AS=American Samoa
            AT=Austria
            AU=Australia
            AW=Aruba
            AX=Åland Islands
            AZ=Azerbaijan
            BA=Bosnia and Herzegovina
            BB=Barbados
            BD=Bangladesh
            BE=Belgium
            BF=Burkina Faso
            BG=Bulgaria
            BH=Bahrain
            BI=Burundi
            BJ=Benin
            BL=Saint Barthélemy
            BM=Bermuda
            BN=Brunei Darussalam
            BO=Bolivia
            BQ=Bonaire, Sint Eustatius and Saba
            BR=Brazil
            BS=Bahamas
            BT=Bhutan
            BV=Bouvet Island
            BW=Botswana
            BY=Belarus
            BZ=Belize
            CA=Canada
            CC=Cocos (Keeling) Islands
            CD=Congo (Democratic Republic of the)
            CF=Central African Republic
            CG=Congo
            CH=Switzerland
            CI=Côte d'Ivoire
            CK=Cook Islands
            CL=Chile
            CM=Cameroon
            CN=China
            CO=Colombia
            CR=Costa Rica
            CU=Cuba
            CV=Cabo Verde
            CW=Curaçao
            CX=Christmas Island
            CY=Cyprus
            CZ=Czechia
            DE=Germany
            DJ=Djibouti
            DK=Denmark
            DM=Dominica
            DO=Dominican Republic
            DZ=Algeria
            EC=Ecuador
            EE=Estonia
            EG=Egypt
            EH=Western Sahara
            ER=Eritrea
            ES=Spain
            ET=Ethiopia
            FI=Finland
            FJ=Fiji
            FK=Falkland Islands
            FM=Micronesia
            FO=Faroe Islands
            FR=France
            GA=Gabon
            GB=United Kingdom
            GD=Grenada
            GE=Georgia
            GF=French Guiana
            GG=Guernsey
            GH=Ghana
            GI=Gibraltar
            GL=Greenland
            GM=Gambia
            GN=Guinea
            GP=Guadeloupe
            GQ=Equatorial Guinea
            GR=Greece
            GS=South Georgia and South Sandwich Islands
            GT=Guatemala
            GU=Guam
            GW=Guinea-Bissau
            GY=Guyana
            HK=Hong Kong
            HM=Heard and McDonald Islands
            HN=Honduras
            HR=Croatia
            HT=Haiti
            HU=Hungary
            ID=Indonesia
            IE=Ireland
            IL=Israel
            IM=Isle of Man
            IN=India
            IO=British Indian Ocean Territory
            IQ=Iraq
            IR=Iran
            IS=Iceland
            IT=Italy
            JE=Jersey
            JM=Jamaica
            JO=Jordan
            JP=Japan
            KE=Kenya
            KG=Kyrgyzstan
            KH=Cambodia
            KI=Kiribati
            KM=Comoros
            KN=Saint Kitts and Nevis
            KP=Korea (Democratic People's Republic of)
            KR=Korea (Republic of)
            KW=Kuwait
            KY=Cayman Islands
            KZ=Kazakhstan
            LA=Lao People's Democratic Republic
            LB=Lebanon
            LC=Saint Lucia
            LI=Liechtenstein
            LK=Sri Lanka
            LR=Liberia
            LS=Lesotho
            LT=Lithuania
            LU=Luxembourg
            LV=Latvia
            LY=Libya
            MA=Morocco
            MC=Monaco
            MD=Moldova
            ME=Montenegro
            MF=Saint Martin (French part)
            MG=Madagascar
            MH=Marshall Islands
            MK=North Macedonia
            ML=Mali
            MM=Myanmar
            MN=Mongolia
            MO=Macao
            MP=Northern Mariana Islands
            MQ=Martinique
            MR=Mauritania
            MS=Montserrat
            MT=Malta
            MU=Mauritius
            MV=Maldives
            MW=Malawi
            MX=Mexico
            MY=Malaysia
            MZ=Mozambique
            NA=Namibia
            NC=New Caledonia
            NE=Niger
            NF=Norfolk Island
            NG=Nigeria
            NI=Nicaragua
            NL=Netherlands
            NO=Norway
            NP=Nepal
            NR=Nauru
            NU=Niue
            NZ=New Zealand
            OM=Oman
            PA=Panama
            PE=Peru
            PF=French Polynesia
            PG=Papua New Guinea
            PH=Philippines
            PK=Pakistan
            PL=Poland
            PM=Saint Pierre and Miquelon
            PN=Pitcairn Islands
            PR=Puerto Rico
            PS=Palestine, State of
            PT=Portugal
            PW=Palau
            PY=Paraguay
            QA=Qatar
            RE=Réunion
            RO=Romania
            RS=Serbia
            RU=Russian Federation
            RW=Rwanda
            SA=Saudi Arabia
            SB=Solomon Islands
            SC=Seychelles
            SD=Sudan
            SE=Sweden
            SG=Singapore
            SH=Saint Helena
            SI=Slovenia
            SJ=Svalbard and Jan Mayen
            SK=Slovakia
            SL=Sierra Leone
            SM=San Marino
            SN=Senegal
            SO=Somalia
            SR=Suriname
            SS=South Sudan
            ST=São Tomé and Príncipe
            SV=El Salvador
            SX=Sint Maarten (Dutch part)
            SY=Syrian Arab Republic
            SZ=Eswatini
            TC=Turks and Caicos Islands
            TD=Chad
            TF=French Southern Territories
            TG=Togo
            TH=Thailand
            TJ=Tajikistan
            TK=Tokelau
            TL=Timor-Leste
            TM=Turkmenistan
            TN=Tunisia
            TO=Tonga
            TR=Türkiye
            TT=Trinidad and Tobago
            TV=Tuvalu
            TW=Taiwan
            TZ=Tanzania
            UA=Ukraine
            UG=Uganda
            UM=United States Minor Outlying Islands
            US=United States
            UY=Uruguay
            UZ=Uzbekistan
            VA=Holy See (Vatican City State)
            VC=Saint Vincent and Grenadines
            VE=Venezuela
            VG=British Virgin Islands
            VI=U.S. Virgin Islands
            VN=Viet Nam
            VU=Vanuatu
            WF=Wallis and Futuna
            WS=Samoa
            XK=Kosovo
            YE=Yemen
            YT=Mayotte
            ZA=South Africa
            ZM=Zambia
            ZW=Zimbabwe
            """;

    private static final Map<String, String> NAMES = parse();

    private CountryNames() {
    }

    private static Map<String, String> parse() {
        Map<String, String> names = new HashMap<>();
        for (String line : TABLE.split("\\R")) {
            int separator = line.indexOf('=');
            if (separator > 0) {
                names.put(line.substring(0, separator).strip(), line.substring(separator + 1).strip());
            }
        }
        return Collections.unmodifiableMap(names);
    }

    /** The localized name of {@code code}, or {@code null} when the table does not know it. */
    static String name(String code) {
        if (code == null) {
            return null;
        }
        String region = code.strip().toUpperCase(java.util.Locale.ROOT);
        String english = NAMES.get(region);
        if (english == null || Messages.LANGUAGE.equals("en") || !region.matches("[A-Z]{2}")) {
            return english;
        }
        String local = java.util.Locale.of("", region).getDisplayCountry(java.util.Locale.forLanguageTag(Messages.LANGUAGE));
        return local.equals(region) ? english : local;
    }

    /** "DE - Germany" for a known code, otherwise {@code code} unchanged. */
    static String label(String code) {
        String name = name(code);
        return name == null ? code : code.strip() + " - " + name;
    }

    /** Every code in the table, ordered by English name. */
    static java.util.List<String> codesByName() {
        return NAMES.entrySet().stream()
            .sorted(Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER))
            .map(Map.Entry::getKey)
            .toList();
    }

    /** The number of codes in the table. */
    static int size() {
        return NAMES.size();
    }
}
