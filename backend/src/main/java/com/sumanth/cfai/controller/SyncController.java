package com.sumanth.cfai.controller;

import com.sumanth.cfai.data.CodeforcesSyncService;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/sync")
@CrossOrigin(origins = "*")
public class SyncController {

    private final CodeforcesSyncService syncService;

    public SyncController(CodeforcesSyncService syncService) {
        this.syncService = syncService;
    }

    @PostMapping("/{handle}")
    public CodeforcesSyncService.SyncSummary sync(
            @PathVariable String handle,
            @RequestParam(defaultValue = "false") boolean refreshProblems
    ) {
        return syncService.syncUser(handle, refreshProblems);
    }
}
