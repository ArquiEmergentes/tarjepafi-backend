package com.pafisolutions.tarjepafi.credentials.interfaces.rest;

import com.pafisolutions.tarjepafi.credentials.application.CredentialService;
import com.pafisolutions.tarjepafi.credentials.interfaces.rest.CredentialResources.CredentialResource;
import com.pafisolutions.tarjepafi.shared.application.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The card of whoever is signed in, whatever their role. */
@RestController
@Tag(name = "Credentials")
public class OwnCardController {

  private final CredentialService credentials;

  public OwnCardController(CredentialService credentials) {
    this.credentials = credentials;
  }

  @GetMapping("/api/v1/auth/me/credential")
  @Operation(
      summary = "My card, with its holder",
      description =
          "The signed-in user's ACTIVE card, or else the one whose status changed last. `availableActions` is "
              + "always empty: only an administrator changes cards. 404 CREDENTIAL_NOT_FOUND (the account has no "
              + "holder, as the administrators, or the holder has no card).")
  public CredentialResource myCard(@AuthenticationPrincipal AuthenticatedUser caller) {
    return CredentialResource.own(credentials.ownCard(caller.cardHolderId()));
  }
}
