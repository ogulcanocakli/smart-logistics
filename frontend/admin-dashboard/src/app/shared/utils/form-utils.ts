import { AbstractControl, FormGroup } from '@angular/forms';
import { ApiError } from './api-error';

/** Sunucu dogrulama hatalarini (alan bazli) ilgili form kontrollerine yazar; kontrolu 'server' hatasiyla isaretler. */
export function applyServerErrors(form: FormGroup, error: ApiError): void {
  for (const [field, message] of Object.entries(error.fieldErrors)) {
    const control = form.get(field);
    if (control) {
      control.setErrors({ server: message });
      control.markAsTouched();
    }
  }
}

/** Kullaniciya gosterilecek ilk hata metni (UX dogrulamasi + sunucu mesaji). */
export function errorText(control: AbstractControl | null, label = 'This field'): string {
  const errors = control?.errors;
  if (!errors) {
    return '';
  }
  if (errors['server']) {
    return String(errors['server']);
  }
  if (errors['required']) {
    return `${label} is required`;
  }
  if (errors['maxlength']) {
    return `${label} must be at most ${errors['maxlength'].requiredLength} characters`;
  }
  if (errors['min']) {
    return `${label} must be at least ${errors['min'].min}`;
  }
  if (errors['pattern']) {
    return `${label} has an invalid format`;
  }
  if (errors['email']) {
    return 'Enter a valid email address';
  }
  return `${label} is invalid`;
}
