package com.tjxt.tjcommon.Security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.apache.ibatis.type.JdbcType;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SensitiveFieldCryptoTest {

    @Test
    @DisplayName("手机号使用随机 IV 加密，解密结果不变，盲索引稳定")
    void encryptsWithRandomIvAndStableBlindIndex() {
        SensitiveFieldCrypto crypto = cryptoWithKeys((byte) 1, (byte) 2);
        String phone = "13800138000";

        String first = crypto.encrypt(phone);
        String second = crypto.encrypt(phone);

        assertNotEquals(first, second);
        assertEquals(phone, crypto.decrypt(first));
        assertEquals(phone, crypto.decrypt(second));
        assertEquals(crypto.blindIndex(phone), crypto.blindIndex(phone));
        assertNotEquals(crypto.blindIndex(phone), crypto.blindIndex("13900139000"));
    }

    @Test
    @DisplayName("密文被篡改时必须解密失败")
    void rejectsTamperedCiphertext() {
        SensitiveFieldCrypto crypto = cryptoWithKeys((byte) 3, (byte) 4);
        String ciphertext = crypto.encrypt("13800138000");
        String tampered = ciphertext.substring(0, ciphertext.length() - 2) + "AA";

        assertThrows(IllegalStateException.class, () -> crypto.decrypt(tampered));
    }

    @Test
    @DisplayName("MyBatis TypeHandler 写入密文并读取明文")
    void mybatisTypeHandlerRoundTrip() throws Exception {
        SensitiveFieldCrypto crypto = cryptoWithKeys((byte) 5, (byte) 6);
        SensitiveFieldCryptoHolder.configure(crypto);
        EncryptedStringTypeHandler handler = new EncryptedStringTypeHandler();
        PreparedStatement statement = mock(PreparedStatement.class);
        ResultSet resultSet = mock(ResultSet.class);

        handler.setNonNullParameter(statement, 1, "13800138000", JdbcType.VARCHAR);

        ArgumentCaptor<String> ciphertext = ArgumentCaptor.forClass(String.class);
        verify(statement).setString(org.mockito.ArgumentMatchers.eq(1), ciphertext.capture());
        assertTrue(ciphertext.getValue().startsWith("v1:"));
        when(resultSet.getString("cell_phone")).thenReturn(ciphertext.getValue());
        assertEquals("13800138000", handler.getNullableResult(resultSet, "cell_phone"));
    }

    private static SensitiveFieldCrypto cryptoWithKeys(byte encryptionByte, byte indexByte) {
        FieldEncryptionProperties properties = new FieldEncryptionProperties();
        properties.setEnabled(true);
        properties.setKey(Base64.getEncoder().encodeToString(filledKey(encryptionByte)));
        properties.setBlindIndexKey(Base64.getEncoder().encodeToString(filledKey(indexByte)));
        return new SensitiveFieldCrypto(properties);
    }

    private static byte[] filledKey(byte value) {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, value);
        return key;
    }
}
