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
          .put("incomingMarker","Pago recibido").put("templates",new JSONArray().put(body)).put("currency","PEN").put("senderLabel",true)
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
    @Test public void rejectUnsafeTemplates()throws Exception{
        assertNull(UniversalPayRule.from(rule("test.synthetic.bank","EXCLUSIVE_BUSINESS_APP","OTP S/ {amount}")));
        assertNull(UniversalPayRule.from(rule("test.synthetic.bank","EXCLUSIVE_BUSINESS_APP","S/ {amount} {code}")));
        assertNull(UniversalPayRule.from(rule("test.synthetic.bank","EXCLUSIVE_BUSINESS_APP","{sender}{amount}")));
        JSONObject j=rule("test.synthetic.bank","EXCLUSIVE_BUSINESS_APP","{sender} abonó S/ {amount}");
        j.put("senderLabel",false);UniversalPayRule p=UniversalPayRule.from(j);assertNull(p.parse("Pago recibido","Ana Per* abonó S/ 10","").sender);
    }
}
