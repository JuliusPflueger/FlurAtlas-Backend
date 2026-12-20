package com.fluratlas.marking;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
class MarkingController {
    private final MarkingUseCase markings;
    private final ParcelReviewUseCase reviews;

    @PostMapping("/markings/{id}/review")
    ParcelReviewUseCase.Review review(@PathVariable Long id) { return reviews.check(id); }


    @GetMapping("/markings")
    List<MarkingUseCase.Marking> list() {
        return markings.list();
    }

    @PostMapping("/markings")
    @ResponseStatus(HttpStatus.CREATED)
    MarkingUseCase.Marking create(@Valid @RequestBody MarkingUseCase.Create request) {
        return markings.create(request);
    }

    @PatchMapping("/markings/{id}")
    MarkingUseCase.Marking update(@PathVariable Long id, @Valid @RequestBody MarkingUseCase.Change request) {
        return markings.update(id, request);
    }

    @DeleteMapping("/markings/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable Long id, @RequestParam long version) {
        markings.delete(id, version);
    }

    @GetMapping("/statistics")
    List<MarkingUseCase.Statistics> statistics() {
        return markings.statistics();
    }
}
