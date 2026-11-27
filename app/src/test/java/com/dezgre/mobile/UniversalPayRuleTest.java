package com.dezgre.mobile;
import org.json.JSONObject;
import org.json.JSONArray;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class UniversalPayRuleTest {
    private JSONObject rule(String pkg,String mode,String body)throws Exception{
        return new JSONObject().put("version",3).put("packageName",pkg).put("mode",mode).put("title","Pago recibido")
          .put("incomingMarker","Pago recibido").put("amountMarker","S/").put("templates",new JSONArray().put(body)).put("currency","PEN").put("senderLabel",true)
          .put("revision","aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
    }
    @Test public void newProviderFromConfiguration()throws Exception{
        UniversalPayRule p=UniversalPayRule.from(rule("test.synthetic.bank","EXCLUSIVE_BUSINESS_APP","{sender} abonó S/ {amount}"));
        assertNotNull(p);PayNoticeParser.Incoming e=p.parse("Pago recibido","Ana Per* abonó S/ 109.50","");
        assertNotNull(e);assertEquals(10950L,e.cents);assertEquals("Ana Per*",e.sender);assertNull(e.verificationCode);
        assertNull(p.parse("Inicio de sesión","Ana Per* abonó S/ 109.50",""));
        assertNull(p.parse("Pago recibido","Ana Per* abonó S/ 109.50 OTP 123456",""));
        assertNull(p.parse("Pago recibido","Ana Per* abonó S/ 109.50 saldo 1000",""));
        assertNull(p.parse("Pago recibido","Ana Per* abonó S/ 109.50 extra",""));
        assertNull(p.parse("Pago recibido","Ana Perez abonó S/ 1.50","").sender);
        UniversalPayRule second=UniversalPayRule.from(rule("test.other.bank","EXCLUSIVE_BUSINESS_APP","Recibiste S/ {amount} de {sender}"));
        assertNotNull(second);assertEquals(500L,second.parse("Pago recibido","Recibiste S/ 5 de Ana Per*","").cents);
    }
    @Test public void mixedReceiverMustMatch()throws Exception{
        UniversalPayRule p=UniversalPayRule.from(rule("test.mixed.bank","IDENTIFIED_BUSINESS_RECEIVER","{sender} abonó S/ {amount} a {receiver}"));
        assertNotNull(p);String hash=NotificationSoundCache.hash("Empresa Norte");
        assertNotNull(p.parse("Pago recibido","Ana Per* abonó S/ 10 a Empresa Norte",hash));
        assertNull(p.parse("Pago recibido","Ana Per* abonó S/ 10 a Persona Privada",hash));
        assertNull(p.parse("Pago recibido","Ana Per* abonó S/ 10 a Empresa Norte",""));
        assertNull(UniversalPayRule.from(rule("test.mixed.bank","IDENTIFIED_BUSINESS_RECEIVER","S/ {amount}")));
    }
    @Test public void differentCurrencyMarkersAndSharedPackage()throws Exception{
        String pkg="test.shared.bank";
        JSONObject one=rule(pkg,"EXCLUSIVE_BUSINESS_APP","{sender} abonó S/ {amount}");
        JSONObject two=rule(pkg,"EXCLUSIVE_BUSINESS_APP","Recibiste {amount} soles").put("amountMarker","soles");
        assertNotNull(UniversalPayRule.from(two));
        assertEquals(10950L,UniversalPayRule.from(two).parse("Pago recibido","Recibiste 109.50 soles","").cents);
        assertNull(UniversalPayRule.from(two.put("amountMarker","PEN")));
        two.put("amountMarker","soles");
        PayCapture.Account a=new PayCapture.Account(new JSONObject().put("provider","TEST1").put("consented",true),one);
        PayCapture.Account b=new PayCapture.Account(new JSONObject().put("provider","TEST2").put("consented",true),two);
        String hash=NotificationSoundCache.hash("test");
        assertSame(a,PayNotificationListener.select(java.util.Arrays.asList(a,b),pkg,"Pago recibido","Ana Per* abonó S/ 10",x->hash).account);
        assertSame(b,PayNotificationListener.select(java.util.Arrays.asList(a,b),pkg,"Pago recibido","Recibiste 10 soles",x->hash).account);
        assertNull(PayNotificationListener.select(java.util.Arrays.asList(a,a),pkg,"Pago recibido","Ana Per* abonó S/ 10",x->hash));
        assertNull(PayNotificationListener.select(java.util.Arrays.asList(a,b),"test.other.bank","Pago recibido","Recibiste 10 soles",x->hash));
        assertNull(PayNotificationListener.select(java.util.Arrays.asList(a,b),pkg,"Pago recibido","Recibiste 10 soles",x->""));
    }
    @Test public void suppliedYapeAndPlinSamples()throws Exception{
        JSONObject y=rule("test.yape.package","EXCLUSIVE_BUSINESS_APP","{sender} te envió un pago por S/ {amount}")
            .put("title","Confirmación de Pago").put("incomingMarker","te envió un pago por")
            .put("senderPolicy","MASK_FULL").put("receiptCodeMarker","El cód. de seguridad es:")
            .put("caseInsensitive",true).put("flexibleSpaces",true).put("optionalFinalPeriod",true)
            .put("templates",new JSONArray().put("{sender} te envió un pago por S/ {amount}. El cód. de seguridad es: {receipt3}").put("{sender} te envió un pago por S/ {amount}").put("Yape! {sender} te envió un pago por S/ {amount}"));
        UniversalPayRule p=UniversalPayRule.from(y);assertNotNull(p);
        PayNoticeParser.Incoming withCode=p.parse("Confirmación de Pago","Ana Ori* te envió un pago por S/ 109. El cód. de seguridad es: 501","");
        assertNotNull(withCode);assertEquals(10900L,withCode.cents);assertEquals("501",withCode.verificationCode);
        PayNoticeParser.Incoming without=p.parse("CONFIRMACIÓN DE PAGO","Yape! NOMBRE DEL REMITENTE te envió un pago por S/ 30","");
        assertNotNull(without);assertEquals(3000L,without.cents);assertNull(without.verificationCode);assertTrue(UniversalPayRule.masked(without.sender));
        assertEquals("007",p.parse("confirmación de pago","Ana Ori* te envió un pago por S/10,50.\nEl cód. de seguridad es: 007.","").verificationCode);
        assertNull(p.parse("Confirmación de Pago","Ana Ori* te envió un pago por S/ 109. El cód. de seguridad es: 123456",""));
        assertNull(p.parse("Confirmación de Pago","Ana Ori* te envió un pago por S/ 109. El cód. de seguridad es: 007 OTP 123456",""));
        assertNull(p.parse("Inicio de sesión","Ana Ori* te envió un pago por S/ 109. El cód. de seguridad es: 007",""));
        JSONObject pl=rule("test.bbva.package","EXCLUSIVE_BUSINESS_APP","{sender} te plineó S/ {amount}")
            .put("title","¡Recibiste un Plin! 💸").put("incomingMarker","te plineó").put("senderPolicy","MASK_FULL")
            .put("caseInsensitive",true).put("flexibleSpaces",true).put("optionalFinalPeriod",true)
            .put("titles",new JSONArray().put("¡Recibiste un Plin! 💸").put("¡Recibiste un Plin!"));
        UniversalPayRule q=UniversalPayRule.from(pl);assertNotNull(q);
        PayNoticeParser.Incoming e=q.parse("¡Recibiste un Plin! 💸","NOMBRE DEL REMITENTE te plineó S/1.","");
        assertNotNull(e);assertEquals(100L,e.cents);assertNull(e.verificationCode);
        assertEquals(1050L,q.parse("¡RECIBISTE UN PLIN!","Nombre Apellido te plineó S/ 10.50.","").cents);
        assertNull(q.parse("¡Recibiste un Plin! 💸","Nombre Apellido te plineó S/1. Tu saldo es 900",""));
        assertNull(q.parse("¡Recibiste un Plin! 💸","Nombre Apellido te plineó S/1. Código de acceso 123",""));
        JSONObject changed=rule("test.bbva.package","EXCLUSIVE_BUSINESS_APP","{sender} depositó S/ {amount}").put("title","Abono nuevo").put("incomingMarker","depositó");
        UniversalPayRule updated=UniversalPayRule.from(changed);assertNotNull(updated);
        assertNotNull(updated.parse("Abono nuevo","Ana Ori* depositó S/ 7",""));assertNull(q.parse("Abono nuevo","Ana Ori* depositó S/ 7",""));
    }
    @Test public void rejectUnsafeTemplates()throws Exception{
        assertNull(UniversalPayRule.from(rule("test.synthetic.bank","EXCLUSIVE_BUSINESS_APP","OTP S/ {amount}")));
        assertNull(UniversalPayRule.from(rule("test.synthetic.bank","EXCLUSIVE_BUSINESS_APP","S/ {amount} {code}")));
        assertNull(UniversalPayRule.from(rule("test.synthetic.bank","EXCLUSIVE_BUSINESS_APP","{sender}{amount}")));
        JSONObject j=rule("test.synthetic.bank","EXCLUSIVE_BUSINESS_APP","{sender} abonó S/ {amount}");
        j.put("senderLabel",false);UniversalPayRule p=UniversalPayRule.from(j);assertNull(p.parse("Pago recibido","Ana Per* abonó S/ 10","").sender);
    }
}
