package com.spiceroute.feedback.ai;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PiiStripperTest {
    @Test void removesBangladeshiPhoneNumbers() {
        assertEquals("Call me at [phone]", PiiStripper.strip("Call me at 01712345678"));
    }
    @Test void removesInternationalPhoneNumbers() {
        assertEquals("Call me at [phone]", PiiStripper.strip("Call me at +1 212 555 0199"));
    }
    @Test void removesEmailsAndUrls() {
        assertEquals("[email] [url]", PiiStripper.strip("customer@example.com https://example.com/profile"));
    }
    @Test void removesExplicitNameIdentification() {
        assertEquals("[name] enjoyed the food", PiiStripper.strip("My name is John Doe enjoyed the food"));
    }
    @Test void removesGovernmentIdentifiersAndDatesOfBirth() {
        String result = PiiStripper.strip("NID: 1234567890123, DOB: 01/02/1990");
        assertTrue(result.contains("[id]"));
        assertTrue(result.contains("[date]"));
        assertFalse(result.contains("1234567890123"));
    }
    @Test void removesAddressPhrasesAndIpAddresses() {
        String result = PiiStripper.strip("My address is 12 Lake Road, Dhaka. IP 192.168.1.10");
        assertTrue(result.contains("[address]"));
        assertTrue(result.contains("[ip]"));
        assertFalse(result.contains("192.168.1.10"));
    }
    @Test void doesNotTreatCalendarDatesAsPhoneNumbers() {
        assertEquals("Restaurant opened on 2026-12-27",
                PiiStripper.strip("Restaurant opened on 2026-12-27"));
    }
    @Test void leavesOrdinaryStatementsAlone() {
        assertEquals("I am happy with the food", PiiStripper.strip("I am happy with the food"));
    }
    @Test void handlesNullAndBlank() {
        assertEquals("", PiiStripper.strip(null));
        assertEquals("", PiiStripper.strip("   "));
    }
}
