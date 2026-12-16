#!/usr/bin/env python3
"""Generates facturx-desktop/src/main/resources/com/facturxutils/desktop/en16931-bt-paths.json.

Development-time only: the application never runs this and never parses XSDs at run time.

Inputs (none of them is checked in; the script takes their paths):
  --mapping     docs/en16931-2017-syntax.md of phax/en16931-cii2ubl (Apache License 2.0): the EN 16931
                three-way field mapping, with each BT's id, name, UBL Invoice, UBL Credit Note and CII D16B
                path. https://github.com/phax/en16931-cii2ubl/blob/main/docs/en16931-2017-syntax.md
  --cii-xsd     the directory holding CrossIndustryInvoice_100pD16B.xsd and
                CrossIndustryInvoice_ReusableAggregateBusinessInformationEntity_100pD16B.xsd
                (external/schemas/d16b/data/standard in the ph-cii-d16b jar).
  --ubl-xsd-dir the UBL 2.1 XSD directory holding maindoc/ and common/ (external/schemas/ubl21 in the
                ph-ubl21 jar).

Every path is checked against the schemas: each step must be a child the schema allows under the step
before it. A row whose path the mapping writes relative to a section's base path but which is really
relative to the document (BT-110 under BG-22) is tried both ways; a row that fits neither is left out
and listed on stderr. The mapping abbreviates some names ("Seller tax rep name"); they are written out
("Seller tax representative name") so that a validator message naming the term in words finds it.

Run: python generate_bt_paths.py --mapping ... --mapping-commit <sha> --cii-xsd ... --ubl-xsd-dir ... > en16931-bt-paths.json
"""
import argparse
import json
import os
import re
import sys
import xml.etree.ElementTree as ET

XS = '{http://www.w3.org/2001/XMLSchema}'
TICK = re.compile(r'`([^`]*)`')
ROW_ID = re.compile(r'^BT-\d+$')

# Word-level expansions of the mapping's abbreviated names, applied in order.
NAME_EXPANSIONS = [
    (re.compile(r'\bID$'), 'identifier'),
    (re.compile(r'\bVAT ID\b'), 'VAT identifier'),
    (re.compile(r'\brep\b'), 'representative'),
    (re.compile(r'\binfo\b'), 'information'),
    (re.compile(r'\bPAN\b'), 'primary account number'),
    (re.compile(r'\bcontact telephone$'), 'contact telephone number'),
    (re.compile(r'\bcontact email$'), 'contact email address'),
]

# BTs whose element is shared with other BTs and told apart only by a qualifier (a type code, the charge
# indicator, a scheme id, a second currency). "Is this element missing" cannot be answered by path alone.
# Rows the mapping already marks with a qualifier, alternatives ("A or B") or an attribute are left out
# as well, by the reader.
AMBIGUOUS = {'BT-17', 'BT-18', 'BT-32', 'BT-90', 'BT-111', 'BT-128', 'BT-147'}
# Rows whose qualifier is not needed to find the element: cac:Price holds one cac:AllowanceCharge in
# EN 16931, and its cbc:BaseAmount belongs to BT-148 alone.
QUALIFIER_NOT_NEEDED = {'BT-148'}
# A UBL 2.1 credit note has no cac:ProjectReference; the mapping puts BT-11 on the
# cac:AdditionalDocumentReference it shares with BT-122, so the credit note gets no path for it.
NO_CREDIT_NOTE_ELEMENT = {'BT-11'}
# CII data-type content (udt:DateTimeString, qdt:DateTimeString) is declared in the data-type schemas,
# not in the aggregate types the child order is read from.
DATA_TYPE_PREFIXES = ('udt:', 'qdt:')


# ---------------------------------------------------------------- XSD child order
def child_orders_cii(rab_xsd, main_xsd):
    """element local name -> ordered child local names (the CII element names map to one type each)."""
    types = {}   # complex type name -> ordered child (name, type) pairs
    for xsd in (rab_xsd, main_xsd):
        for ct in ET.parse(xsd).getroot().findall(XS + 'complexType'):
            kids = [(e.get('name'), (e.get('type') or '').split(':')[-1])
                    for seq in ct.findall(XS + 'sequence') for e in seq.findall(XS + 'element')]
            types[ct.get('name')] = kids
    by_name = {}
    for kids in types.values():
        for name, typ in kids:
            if typ in types:
                by_name.setdefault(name, set()).add(typ)
    by_name['CrossIndustryInvoice'] = {'CrossIndustryInvoiceType'}
    order, conflicts = {}, []
    for name, typs in by_name.items():
        if len(typs) > 1:
            conflicts.append(name)
            continue
        order[name] = [k for k, _ in types[next(iter(typs))]]
    return order, conflicts


def child_orders_ubl(main_xsds, cac_xsd):
    types, element_type = {}, {}
    for xsd in list(main_xsds) + [cac_xsd]:
        root = ET.parse(xsd).getroot()
        for ct in root.findall(XS + 'complexType'):
            types[ct.get('name')] = [e.get('ref').split(':')[-1]
                                     for seq in ct.findall(XS + 'sequence') for e in seq.findall(XS + 'element')]
        for e in root.findall(XS + 'element'):
            if e.get('type'):
                element_type[e.get('name')] = e.get('type').split(':')[-1]
    order = {}
    for name, typ in element_type.items():
        if typ in types:
            order[name] = types[typ]
    return order


def fits(path, order, conflicts=()):
    """Whether every step of a /-separated path is a child the schema allows under the step before it."""
    steps = [s.split(':')[-1] for s in path.split('/') if s and not s.startswith(DATA_TYPE_PREFIXES)]
    for parent, child in zip(steps, steps[1:]):
        if parent in conflicts:
            continue
        if child not in order.get(parent, ()):
            return False
    return True


# ---------------------------------------------------------------- the three-way mapping
def normalize(path):
    """Strips the slashes at the ends and folds 'x/..' pairs."""
    out = []
    for step in path.strip('/').split('/'):
        if step == '..' and out:
            out.pop()
        elif step:
            out.append(step)
    return '/'.join(out)


def single_path(cell, qualifier_allowed=False):
    """The path a cell holds, or None when it holds a qualifier or an attribute.

    Of alternatives ("`ram:IBANID` or `ram:ProprietaryID`") the first is kept: the element a missing
    term is suggested as. A term whose alternatives differ in meaning is in AMBIGUOUS."""
    cell = cell.strip()
    paths = TICK.findall(cell)
    rest = TICK.sub('|', cell).strip()
    if qualifier_allowed:
        rest = re.sub(r'\s*\([^)]*\)$', '', rest)
    if not paths or rest != ' or '.join(['|'] * len(paths)):
        return None
    if any('@' in p or ' ' in p for p in paths):
        return None
    return paths[0].strip('/')


def base_parts(line):
    """{'ubl': (path, qualified), 'cn': (path, qualified) or None, 'cii': (path, qualified)}."""
    labels = {'UBL': 'ubl', 'UBL Invoice': 'ubl', 'UBL Credit Note': 'cn', 'UBL CN': 'cn', 'CII': 'cii'}
    parts = {'cn': None}
    for chunk in line.split('—', 1)[1].split(' | '):
        label, _, value = chunk.partition(':')
        key = labels.get(label.strip())
        found = TICK.findall(value)
        if key is None or len(found) != 1:
            raise SystemExit('unexpected base path line: ' + line)
        parts[key] = (found[0].strip('/'), bool(TICK.sub('', value).strip()))
    return parts


def expand_name(name):
    for pattern, replacement in NAME_EXPANSIONS:
        name = pattern.sub(replacement, name)
    return name


def read_mapping(md_path):
    """BT id -> row candidates, and BT id -> reason it was left out.

    A row's candidates are its UBL Invoice, UBL Credit Note and CII paths, each as a list of possible
    paths relative to the document element, the first one being the reading the mapping intends."""
    rows, skipped = {}, {}
    known_cii = []          # CII paths read so far, for the mapping's '.../x' abbreviation
    line_base_cii = None    # the invoice line's CII base: the line sections' '...' paths hang under it
    base = None

    def resolve_cii(path):
        if not path.startswith('.../'):
            return path
        tail = path[4:]
        first = tail.split('/')[0]
        for known in reversed(known_cii):
            steps = known.split('/')
            if first in steps:
                return '/'.join(steps[:steps.index(first)] + [tail])
        if line_base_cii is not None:
            return line_base_cii + '/' + tail
        raise SystemExit('cannot resolve ' + path)

    with open(md_path, encoding='utf-8') as source:
        for raw in source:
            line = raw.strip()
            if line.startswith('## '):
                base = None
                if line.startswith('## Key '):
                    break   # the summary tables after the field sections repeat rows in another layout
                continue
            if line.startswith('Base path'):
                parts = base_parts(line)
                cii = normalize(resolve_cii(parts['cii'][0]))
                known_cii.append(cii)
                if line_base_cii is None and cii.endswith('ram:IncludedSupplyChainTradeLineItem'):
                    line_base_cii = cii
                base = {
                    'ubl': parts['ubl'][0],
                    'cn': (parts['cn'] or parts['ubl'])[0],
                    'cii': cii,
                    'qualified': any(p is not None and p[1] for p in parts.values()),
                }
                continue
            if not line.startswith('| BT-'):
                continue
            cells = [c.strip() for c in line.strip('|').split('|')]
            bt, name = cells[0], cells[1]
            if not ROW_ID.match(bt):
                continue    # an attribute row such as BT-34-1
            relaxed = bt in QUALIFIER_NOT_NEEDED
            ubl, cii = single_path(cells[3], relaxed), single_path(cells[5], relaxed)
            cn = 'same' if cells[4].strip() == '(same)' else single_path(cells[4])
            if ubl is None or cii is None or cn is None:
                skipped[bt] = 'alternatives, a qualifier or an attribute in a path cell'
                continue
            if base is not None and base['qualified']:
                skipped[bt] = 'its section is told apart by a qualifier'
                continue
            cn = ubl if cn == 'same' else cn
            if base is not None:
                ubl_c = [normalize(base['ubl'] + '/' + ubl), normalize(ubl)]
                cn_c = [normalize(base['cn'] + '/' + cn), normalize(cn)]
                cii_c = ([normalize(cii)] if cii.startswith('rsm:') else [])
                cii_c += [normalize(base['cii'] + '/' + cii), normalize(cii)]
            else:
                ubl_c, cn_c, cii_c = [normalize(ubl)], [normalize(cn)], [normalize(resolve_cii(cii))]
            known_cii.append(cii_c[0])
            if bt in rows:
                skipped[bt] = 'listed twice'
                continue
            rows[bt] = {'name': name, 'ubl': ubl_c, 'cn': cn_c, 'cii': cii_c}
    for bt in skipped:
        rows.pop(bt, None)
    return rows, skipped


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--mapping', required=True, help='en16931-2017-syntax.md of phax/en16931-cii2ubl')
    ap.add_argument('--mapping-commit', default='unknown')
    ap.add_argument('--cii-xsd', required=True, help='directory with the CrossIndustryInvoice_*100pD16B.xsd files')
    ap.add_argument('--ubl-xsd-dir', required=True)
    args = ap.parse_args()

    cii_dir = args.cii_xsd
    cii_order, conflicts = child_orders_cii(
        os.path.join(cii_dir, 'CrossIndustryInvoice_ReusableAggregateBusinessInformationEntity_100pD16B.xsd'),
        os.path.join(cii_dir, 'CrossIndustryInvoice_100pD16B.xsd'))
    ubl_dir = args.ubl_xsd_dir
    ubl_order = child_orders_ubl(
        [os.path.join(ubl_dir, 'maindoc', 'UBL-Invoice-2.1.xsd'), os.path.join(ubl_dir, 'maindoc', 'UBL-CreditNote-2.1.xsd')],
        os.path.join(ubl_dir, 'common', 'UBL-CommonAggregateComponents-2.1.xsd'))
    # The root elements are declared in the main documents, not in the common library.
    for root_name in ('Invoice', 'CreditNote'):
        main_xsd = os.path.join(ubl_dir, 'maindoc', 'UBL-%s-2.1.xsd' % root_name)
        ct = ET.parse(main_xsd).getroot().find(XS + 'complexType[@name="%sType"]' % root_name)
        ubl_order[root_name] = [e.get('ref').split(':')[-1] for seq in ct.findall(XS + 'sequence') for e in seq.findall(XS + 'element')]

    rows, skipped = read_mapping(args.mapping)
    for bt in AMBIGUOUS:
        if bt in rows:
            rows.pop(bt)
            skipped[bt] = 'its element is shared with other terms and told apart by a qualifier'

    def first_fitting(candidates, root, order, conflict_names=()):
        for candidate in candidates:
            if fits(root + '/' + candidate, order, conflict_names):
                return root + '/' + candidate
        return None

    terms = {}
    for bt, row in rows.items():
        ubl = first_fitting(row['ubl'], 'Invoice', ubl_order)
        cn = '' if bt in NO_CREDIT_NOTE_ELEMENT else first_fitting(row['cn'], 'CreditNote', ubl_order)
        cii = first_fitting(row['cii'], 'rsm:CrossIndustryInvoice', cii_order, conflicts)
        if not (ubl and cii and (cn or bt in NO_CREDIT_NOTE_ELEMENT)):
            skipped[bt] = 'a path does not fit the schema: ' + ', '.join(
                syntax for syntax, path in (('UBL', ubl), ('UBL Credit Note', cn), ('CII', cii)) if not path)
            continue
        term = {'name': expand_name(row['name']), 'ubl': '/' + ubl, 'cii': '/' + cii}
        if bt in NO_CREDIT_NOTE_ELEMENT:
            term['ublCreditNote'] = ''
        elif cn != ubl.replace('Invoice', 'CreditNote', 1):
            term['ublCreditNote'] = '/' + cn
        terms[bt] = term

    def steps(paths):
        return {step.split(':')[-1] for path in paths for step in path.split('/') if step}
    used_cii = steps(t['cii'] for t in terms.values())
    used_ubl = steps(p for t in terms.values() for p in (t['ubl'], t.get('ublCreditNote', t['ubl'])))
    used_ubl |= {'CreditNote'}

    result = {
        'formatVersion': 1,
        'sources': [
            'BT ids, names (abbreviations written out), UBL and CII paths: phax/en16931-cii2ubl '
            'docs/en16931-2017-syntax.md (Apache License 2.0, commit %s)' % args.mapping_commit,
            'Child order and path check: UN/CEFACT CII D16B and OASIS UBL 2.1 XSDs (ph-cii-d16b, ph-ubl21)',
        ],
        'terms': dict(sorted(terms.items(), key=lambda kv: int(kv[0].split('-')[1]))),
        'ciiOrder': dict(sorted((k, v) for k, v in cii_order.items() if k in used_cii)),
        'ublOrder': dict(sorted((k, v) for k, v in ubl_order.items() if k in used_ubl)),
    }
    json.dump(result, sys.stdout, ensure_ascii=False, indent=1)
    sys.stdout.write('\n')
    print('terms: %d; left out: %d' % (len(terms), len(skipped)), file=sys.stderr)
    for bt, reason in sorted(skipped.items(), key=lambda kv: int(kv[0].split('-')[1])):
        print('  %s: %s' % (bt, reason), file=sys.stderr)


if __name__ == '__main__':
    main()
