package kr.seheon.joobjoob.mail.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;
import kr.seheon.joobjoob.ErrorResponses;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/v1/address")
class PersonalAddressController {

	private final PersonalAddresses addresses;

	PersonalAddressController(PersonalAddresses addresses) {
		this.addresses = addresses;
	}

	@ErrorResponses({ HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND })
	@GetMapping
	PersonalAddresses.Address address(@AuthenticationPrincipal Long user) {
		return addresses.find(user).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	@ErrorResponses({ HttpStatus.BAD_REQUEST, HttpStatus.FORBIDDEN })
	@GetMapping("/suggestion")
	PersonalAddresses.Suggestion suggestion(@AuthenticationPrincipal Long user, @RequestParam String handle) {
		return addresses.suggestion(user, handle);
	}

	@ErrorResponses({ HttpStatus.BAD_REQUEST, HttpStatus.CONFLICT, HttpStatus.FORBIDDEN })
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	PersonalAddresses.Address issue(@AuthenticationPrincipal Long user, @RequestBody IssueRequest request) {
		return addresses.issue(user, request.handle(), request.displayName());
	}

	@ErrorResponses({ HttpStatus.BAD_REQUEST, HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND })
	@PatchMapping
	PersonalAddresses.Address rename(@AuthenticationPrincipal Long user, @RequestBody RenameRequest request) {
		return addresses.rename(user, request.displayName());
	}

	@Schema(requiredProperties = { "handle" })
	record IssueRequest(String handle, String displayName) {
	}

	record RenameRequest(String displayName) {
	}

}
