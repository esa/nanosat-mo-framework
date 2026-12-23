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
package esa.mo.platform.impl.provider.raspberrypi;

import esa.mo.platform.impl.provider.gen.GPSNMEAonlyAdapter;
import java.io.IOException;

/**
 * The GPS adapter of a Raspberry Pi, which has no GNSS receiver. It reports
 * the unit as not available, so every request of the GPS service is answered
 * with a DeviceNotAvailable error instead of a made-up position.
 */
public class GPSUnavailableAdapter extends GPSNMEAonlyAdapter {

    @Override
    public boolean isUnitAvailable() {
        return false;
    }

    @Override
    public String getNMEASentence(final String sentenceIdentifier) throws IOException {
        throw new IOException("This Raspberry Pi has no GNSS receiver");
    }
}
