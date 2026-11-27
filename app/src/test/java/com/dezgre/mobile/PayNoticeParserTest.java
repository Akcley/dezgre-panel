package com.dezgre.mobile;
import org.junit.Test;
import static org.junit.Assert.*;
public class PayNoticeParserTest {
    private Long read(String title,String text){return PayNoticeParser.amount(title,text,"TEST INCOMING","S/","TEST BUSINESS",NotificationSoundCache.hash("Empresa Norte"));}
    @Test public void exactBusinessPayment(){
        assertEquals(Long.valueOf(10900),read("TEST INCOMING","S/ 109.00\nTEST BUSINESS Empresa Norte"));
        assertEquals(Long.valueOf(10950),read("TEST INCOMING S/ 109,50","TEST BUSINESS Empresa Norte"));
    }
    private PayNoticeParser.Incoming yape(String title,String text){return PayNoticeParser.yape(title,text,"Confirmación de Pago","te envió un pago por","S/","El cód. de seguridad es:");}
    @Test public void exactYapeReceiptComparisonCode(){
        PayNoticeParser.Incoming p=yape("Confirmación de Pago","Ana Per* te envió un pago por S/ 159. El cód. de seguridad es: 044");
        assertNotNull(p);assertEquals(15900L,p.cents);assertEquals("Ana Per*",p.sender);assertEquals("044",p.verificationCode);
        assertEquals("007",yape("Confirmación de Pago","Ana Per* te envió un pago por S/ 10,50. El cód. de seguridad es: 007.").verificationCode);
        assertNull(yape("Confirmación de Pago","Ana Per* te envió un pago por S/ 10. El cód. de seguridad es: 123456").verificationCode);
        assertNull(yape("Inicio de sesión","El cód. de seguridad es: 044"));
        assertNull(yape("Confirmación de Pago","Ana Per* te envió un pago por S/ 10. El cód. de seguridad es: 007 OTP 123456").verificationCode);
        assertNull(yape("Confirmación de Pago","Ana Per* te envió un pago por S/ 10").verificationCode);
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
