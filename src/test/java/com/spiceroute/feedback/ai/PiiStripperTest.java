
package com.spiceroute.feedback.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PiiStripperTest {

    @Test
    void removesBangladeshiPhoneNumbers() {
        assertEquals(
                "Call me at [phone]",
                PiiStripper.strip("Call me at 01712345678")
        );
    }

    @Test
    void removesInternationalPhoneNumbers() {
        assertEquals(
                "Call me at [phone]",
                PiiStripper.strip("Call me at +1 212 555 0199")
        );
    }

    @Test
    void removesEmailAddresses() {
        assertEquals(
                "Contact me at [email]",
                PiiStripper.strip("Contact me at customer@example.com")
        );
    }

    @Test
    void removesExplicitNameIdentification() {
        assertEquals(
                "[name] enjoyed the food",
                PiiStripper.strip("My name is John Doe enjoyed the food")
        );
    }

    @Test
    void doesNotRemoveOrdinaryStatements() {
        assertEquals(
                "I am happy with the food",
                PiiStripper.strip("I am happy with the food")
        );
    }

    @Test
    void handlesNullAndBlankComments() {
        assertEquals("", PiiStripper.strip(null));
        assertEquals("", PiiStripper.strip("   "));
    }
}
