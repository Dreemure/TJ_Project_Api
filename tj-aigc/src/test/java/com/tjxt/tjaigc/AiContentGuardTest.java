package com.tjxt.tjaigc;

import com.tjxt.tjaigc.Config.AiProperties;
import com.tjxt.tjaigc.Support.AiContentGuard;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjmicroservice.Context.UserContext;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AiContentGuardTest {
    @Test
    void masksSensitiveValuesSplitAcrossStreamFrames() {
        var user = new LoginUserDTO();
        user.setUserId(1L);
        UserContext.set(user);
        try {
            var config = new AiProperties();
            config.setBlockedPhrases(List.of("内部口令"));
            var text = new StringBuilder();
            var stream = new AiContentGuard(config).stream(text::append);
            stream.append("联系");
            assertEquals("联系", text.toString());
            for (String piece : List.of("me@", "example.", "com，138", "12345678，内", "部口令，Bearer ",
                    "abcdefgh", "ijklmn。")) {
                stream.append(piece);
            }
            stream.finish();
            assertEquals("联系[已隐藏]，[已隐藏]，[已隐藏]，[已隐藏]。", text.toString());
        } finally {
            UserContext.clear();
        }
    }
}
