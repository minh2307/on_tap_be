package vn.rikkei.cinemabox.customer;

import static org.hamcrest.Matchers.hasItems;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** Kiểm thử tự động cho POST /api/customers (Mục 4.2.4a). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CustomerApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private CustomerRepository customerRepository;

    @Test
    void taoKhachHangHopLe_macDinhStandardVaHoTroGold() throws Exception {
        String emailStd = "thu." + UUID.randomUUID() + "@example.com";
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Trần Thị Thu",
                                  "email": "%s"
                                }
                                """.formatted(emailStd)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.fullName").value("Trần Thị Thu"))
                .andExpect(jsonPath("$.email").value(emailStd))
                .andExpect(jsonPath("$.phone").isEmpty())
                .andExpect(jsonPath("$.memberLevel").value("STANDARD"))
                .andExpect(jsonPath("$.createdAt").exists());

        String emailGold = "gold." + UUID.randomUUID() + "@example.com";
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Lê Minh Quân",
                                  "email": "%s",
                                  "phone": "0912345678",
                                  "memberLevel": "GOLD"
                                }
                                """.formatted(emailGold)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.phone").value("0912345678"))
                .andExpect(jsonPath("$.memberLevel").value("GOLD"));
    }

    @Test
    void duLieuSaiQuyTac_tra400ValidationFailedVaKhongTaoBanGhi() throws Exception {
        long countBefore = customerRepository.count();

        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "   ",
                                  "email": "khong-hop-le",
                                  "phone": "12345",
                                  "memberLevel": "VIP"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details[*].field", hasItems("fullName", "email", "phone", "memberLevel")));

        assertEquals(countBefore, customerRepository.count());
    }

    @Test
    void emailTrung_tra409ConflictVaKhongTaoBanGhi() throws Exception {
        long countBefore = customerRepository.count();

        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Nguyễn Văn Trùng",
                                  "email": "an.nguyen@example.com",
                                  "phone": "0912345678"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("CONFLICT"));

        assertEquals(countBefore, customerRepository.count());
    }

    @Test
    void jsonHong_tra400BadRequestKhong500() throws Exception {
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{bad-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));
    }
}
