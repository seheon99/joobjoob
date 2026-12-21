package kr.seheon.joobjoob.mail.internal;

import java.util.UUID;
import kr.seheon.joobjoob.ErrorResponses;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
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
	PersonalAddresses.Address address(@AuthenticationPrincipal UUID user) {
		return addresses.find(user).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	@ErrorResponses({ HttpStatus.BAD_REQUEST, HttpStatus.FORBIDDEN })
	@GetMapping("/options")
	PersonalAddresses.Options options(@AuthenticationPrincipal UUID user, @RequestParam String front) {
		return addresses.options(user, front);
	}

	@ErrorResponses({ HttpStatus.BAD_REQUEST, HttpStatus.FORBIDDEN, HttpStatus.CONFLICT })
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	PersonalAddresses.Address issue(@AuthenticationPrincipal UUID user, @RequestBody IssueRequest request) {
		return addresses.issue(user, request.front(), request.back(), request.displayName());
	}

	@ErrorResponses({ HttpStatus.BAD_REQUEST, HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND })
	@PatchMapping
	PersonalAddresses.Address rename(@AuthenticationPrincipal UUID user, @RequestBody RenameRequest request) {
		return addresses.rename(user, request.displayName());
	}

	record IssueRequest(String front, String back, String displayName) {
	}

	record RenameRequest(String displayName) {
	}

}
