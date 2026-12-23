package com.ziggfreed.mmomobscaling.command;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.protocol.FormattedMessage;
import com.ziggfreed.common.i18n.Msg;

/** How the report's numbers bind: the client pads a double on the engine's own param to three decimals. */
class InspectReportTest {

    @Test
    void aFactorNeverBindsAsTheEnginesOwnDouble() {
        FormattedMessage line = InspectReport.factors("fixture.factors", 1.25, 3.0).getFormattedMessage();
        assertNull(line.params, "no number sits on the line as a bare param");
        assertTrue(Msg.isNumber(line.messageParams.get("hp")), "a fraction is ziggfreed-common's number");
        assertTrue(Msg.isNumber(line.messageParams.get("out")), "and so is a whole one");
    }
}
