package com.doctrace.api.auth;

import org.junit.jupiter.api.Test;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/** Guards against accidentally removing the container-level authentication boundary. */
class DeploymentSecurityDescriptorTest {
    @Test void descriptorRequiresOidcHttpsAndProtectsFutureRoutes() throws Exception {
        Path file = Path.of("src/main/webapp/WEB-INF/web.xml");
        var f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setFeature("http://xml.org/sax/features/external-general-entities", false);
        f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        var doc = f.newDocumentBuilder().parse(Files.newInputStream(file));
        assertEquals("OIDC", doc.getElementsByTagNameNS("*", "auth-method").item(0).getTextContent().trim());
        var constraints = doc.getElementsByTagNameNS("*", "security-constraint");
        boolean defaultProtected = false, healthPublic = false;
        for (int i = 0; i < constraints.getLength(); i++) {
            Element constraint = (Element) constraints.item(i);
            NodeList patterns = constraint.getElementsByTagNameNS("*", "url-pattern");
            List<String> urls = new ArrayList<>();
            for (int j = 0; j < patterns.getLength(); j++) urls.add(patterns.item(j).getTextContent().trim());
            boolean confidential = "CONFIDENTIAL".equals(constraint.getElementsByTagNameNS("*", "transport-guarantee")
                    .item(0).getTextContent().trim());
            assertTrue(confidential, "Every constraint must require confidential transport");
            if (urls.contains("/*")) {
                defaultProtected = constraint.getElementsByTagNameNS("*", "auth-constraint").getLength() == 1;
            }
            if (urls.contains("/health")) {
                healthPublic = constraint.getElementsByTagNameNS("*", "auth-constraint").getLength() == 0;
            }
        }
        assertTrue(defaultProtected, "All future API paths must require OIDC at the container");
        assertTrue(healthPublic, "Health needs an explicit HTTPS-only public exception");
        String cookie = Files.readString(Path.of("src/main/webapp/WEB-INF/undertow-handlers.conf"));
        assertTrue(cookie.contains("samesite-cookie(mode=Lax, cookie-pattern=JSESSIONID)"));
    }
}
