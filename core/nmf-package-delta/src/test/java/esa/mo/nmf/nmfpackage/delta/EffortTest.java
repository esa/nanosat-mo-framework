/* ----------------------------------------------------------------------------
 * Copyright (C) 2026      European Space Agency
 *                         European Space Operations Centre
 *                         Darmstadt
 *                         Germany
 * ----------------------------------------------------------------------------
 * System                : ESA NanoSat MO Framework
 * ----------------------------------------------------------------------------
 * Licensed under European Space Agency Public License (ESA-PL) Weak Copyleft – v2.4
 * You may not use this file except in compliance with the License.
 *
 * Except as expressly set forth in this License, the Software is provided to
 * You on an "as is" basis and without warranties of any kind, including without
 * limitation merchantability, fitness for a particular purpose, absence of
 * defects or errors, accuracy or non-infringement of intellectual property rights.
 *
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * ----------------------------------------------------------------------------
 */
package esa.mo.nmf.nmfpackage.delta;

import org.junit.Assert;
import org.junit.Test;

/**
 * Tests which encoding each level of effort has.
 */
public class EffortTest {

    /**
     * Each level must keep its encoding, so that a spacecraft can always read
     * the deltas of the levels that it had when it was launched.
     */
    @Test
    public void eachEffortHasItsEncoding() {
        Assert.assertEquals(Encoding.NMF, Effort.parse("normal").encoding());
        Assert.assertEquals(Encoding.PREDICTED, Effort.parse("high").encoding());
        Assert.assertEquals(Encoding.PREDICTED, Effort.parse("HIGH").encoding());
    }

    @Test
    public void theDefaultIsTheNormalEffort() {
        Assert.assertEquals(Effort.NORMAL.encoding(), DeltaOptions.DEFAULT.encoding());
    }

    @Test
    public void anUnknownEffortIsRefused() {
        IllegalArgumentException ex = Assert.assertThrows(IllegalArgumentException.class, () -> Effort.parse("max"));
        Assert.assertEquals("The effort is not known: max (known: normal, high)", ex.getMessage());
    }

    @Test
    public void noEffortHasTheEncodingVCDIFF() {
        Assert.assertTrue(Effort.hasEncoding(Encoding.NMF));
        Assert.assertTrue(Effort.hasEncoding(Encoding.PREDICTED));
        Assert.assertFalse(Effort.hasEncoding(Encoding.VCDIFF));
    }
}
