import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { AuthService } from '../../../../core/services/auth.service';
import { LoginRequest } from '../../../../core/models/login-request.model';
import { ActivatedRoute, Router } from '@angular/router';
import { errorMessage } from '../../../../core/utils/service-refusal';

@Component({
  selector: 'app-login',
  imports: [FormsModule],
  templateUrl: './login.html',
  styleUrl: './login.scss',
})
export class LoginComponent {
  private authService = inject(AuthService);
  private router = inject(Router);
  private route = inject(ActivatedRoute);

  loginRequest: LoginRequest = {
    username: '',
    password: '',
  };

  readonly accountCreated = signal(
    Boolean(
      (this.router.getCurrentNavigation()?.extras.state as { accountCreated?: boolean } | undefined)
        ?.accountCreated,
    ),
  );
  readonly errorMessage = signal('');

  onSubmit(): void {
    this.errorMessage.set('');
    this.accountCreated.set(false);

    this.authService.login(this.loginRequest).subscribe({
      next: () => {
        // The trader comes back to the page they were on or asked for. Only a path of this site.
        const returnUrl = this.route.snapshot.queryParamMap.get('returnUrl');
        this.router.navigateByUrl(/^\/(?![/\\])/.test(returnUrl ?? '') ? returnUrl! : '/');
      },
      error: (error: { status?: number }) => {
        this.errorMessage.set(
          error.status === 401 || error.status === 403
            ? 'Nom d’utilisateur ou mot de passe incorrect.'
            : errorMessage(error, 'La connexion n’a pas abouti. Réessayez plus tard.'),
        );
      },
    });
  }
}
