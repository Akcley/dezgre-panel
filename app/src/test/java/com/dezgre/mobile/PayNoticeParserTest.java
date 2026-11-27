package com.dezgre.mobile;
import org.junit.Test;
import static org.junit.Assert.*;
public class PayNoticeParserTest {
    private Long read(String title,String text){return PayNoticeParser.amount(title,text,"TEST INCOMING","S/","TEST BUSINESS",NotificationSoundCache.hash("Empresa Norte"));}
    @Test public void exactBusinessPayment(){
        assertEquals(Long.valueOf(10900),read("TEST INCOMING","S/ 109.00\nTEST BUSINESS Empresa Norte"));
        assertEquals(Long.valueOf(10950),read("TEST INCOMING S/ 109,50","TEST BUSINESS Empresa Norte"));
    }
    @Test public void rejectPrivateOrAmbiguous(){
        assertNull(read("TEST INCOMING","S/ 109.00\nTEST BUSINESS Personal"));
        assertNull(read("TEST INCOMING","S/ 109.00"));
        assertNull(read("TEST INCOMING","S/ 109.00\nTEST BUSINESS Empresa Norte\nTEST BUSINESS Personal"));
        assertNull(read("TEST INCOMING","S/ 109.00\nTEST BUSINESS Empresa Norte\nOTP 123456"));
        assertNull(read("TEST OUTGOING","S/ 109.00\nTEST BUSINESS Empresa Norte"));
        assertNull(read("TEST INCOMING","S/ 1,000\nTEST BUSINESS Empresa Norte"));
        assertNull(read("TEST INCOMING","S/ 109.00\nTEST BUSINESS Empresa Norte\nSaldo S/ 200"));
    }
}
