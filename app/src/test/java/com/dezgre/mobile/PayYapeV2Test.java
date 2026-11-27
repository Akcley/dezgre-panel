package com.dezgre.mobile;
import org.junit.Test;
import static org.junit.Assert.*;
public class PayYapeV2Test {
    private PayNoticeParser.Incoming parse(String title,String body){
        return PayNoticeParser.yape(title,body,"Confirmación de Pago","te envió un pago por","S/","El cód. de seguridad es:");
    }
    @Test public void receivesMaskedPayment(){
        PayNoticeParser.Incoming p=parse("Confirmación de Pago","Ana Per* te envió un pago por S/ 109.00. El cód. de seguridad es: 123");
        assertNotNull(p);assertEquals(10900L,p.cents);assertEquals("Ana Per*",p.sender);
    }
    @Test public void neverReturnsUnmaskedName(){
        PayNoticeParser.Incoming p=parse("Confirmación de Pago","Ana Perez te envió un pago por S/ 1.50");
        assertNotNull(p);assertEquals(150L,p.cents);assertNull(p.sender);
    }
    @Test public void rejectsOtherNotifications(){
        assertNull(parse("Código de seguridad","Ana Per* te envió un pago por S/ 109.00"));
        assertNull(parse("Confirmación de Pago","Enviaste S/ 109.00"));
        assertNull(parse("Confirmación de Pago","Ana Per* te envió un pago por S/ 0.00"));
        assertNull(parse("Confirmación de Pago","Ana Per* te envió un pago por S/ 109.00 saldo S/ 1000"));
        assertNull(parse("Confirmación de Pago","12345 te envió un pago por S/ 109.00"));
    }
}
