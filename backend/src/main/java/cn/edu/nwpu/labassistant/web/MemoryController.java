package cn.edu.nwpu.labassistant.web;

import cn.edu.nwpu.labassistant.auth.CurrentUser;
import cn.edu.nwpu.labassistant.auth.CurrentUserHolder;
import cn.edu.nwpu.labassistant.booking.BookingException;
import cn.edu.nwpu.labassistant.memory.VaultMemory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
public class MemoryController {

    private final VaultMemory memory;

    public MemoryController(VaultMemory memory) {
        this.memory = memory;
    }

    @PostMapping("/api/memory/records")
    public VaultMemory.Note saveRecord(@RequestBody(required = false) RecordRequest body) {
        if (body == null) {
            throw new BookingException("INVALID_ARGUMENT", "先写下这次实验");
        }
        return memory.saveRecord(author(), body.title(), body.equipment(), body.body());
    }

    @PostMapping("/api/memory/knowledge")
    public VaultMemory.Note saveKnowledge(@RequestBody(required = false) KnowledgeRequest body) {
        if (body == null) {
            throw new BookingException("INVALID_ARGUMENT", "要写明从哪条记录挖出了什么");
        }
        return memory.saveKnowledge(author(), body.recordId(), body.title(), body.body());
    }

    @PostMapping("/api/memory/links")
    public VaultMemory.Note link(@RequestBody(required = false) LinkRequest body) {
        if (body == null) {
            throw new BookingException("INVALID_ARGUMENT", "要写明记录和知识");
        }
        return memory.link(body.recordId(), body.title());
    }

    @GetMapping("/api/memory/search")
    public List<VaultMemory.Hit> search(@RequestParam(value = "q", required = false) String query) {
        author();
        return memory.search(query);
    }

    @GetMapping("/api/memory/clues")
    public List<VaultMemory.Hit> clues(@RequestParam("recordId") String recordId) {
        author();
        return memory.clues(recordId);
    }

    @ExceptionHandler(BookingException.class)
    public ResponseEntity<Map<String, String>> handle(BookingException ex) {
        return ResponseEntity.status(ex.httpStatus()).body(Map.of(
                "code", ex.code(),
                "message", ex.getMessage()
        ));
    }

    private static String author() {
        CurrentUser user = CurrentUserHolder.get();
        if (user == null) {
            throw new BookingException("UNAUTHENTICATED", "未登录");
        }
        return user.username();
    }

    public record RecordRequest(String title, String equipment, String body) {
    }

    public record KnowledgeRequest(String recordId, String title, String body) {
    }

    public record LinkRequest(String recordId, String title) {
    }
}
