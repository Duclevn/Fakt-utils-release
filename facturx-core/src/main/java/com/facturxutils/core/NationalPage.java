package com.facturxutils.core;

import com.helger.phlox.api.model.PhloxInvoice;
import java.util.Map;

/**
 * One invoice of a national format as the visualizer draws it.
 *
 * @param labels the template's labels that say something else for this invoice, such as {@code app.paid} where the
 *     invoice deducts a withholding tax
 */
record NationalPage(PhloxInvoice invoice, Map<String, String> labels) {
}
