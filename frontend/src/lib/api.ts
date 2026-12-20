import { API_URL } from "./config";
import { clearAuthToken, getAuthToken } from "./authToken";
import type {
  ApiErrorBody,
  AuthResponse,
  SignupRequest,
  UserProfile,
  BookingResponse,
  ConfirmBookingRequest,
  Coupon,
  CouponPreview,
  EventFilters,
  EventSeatMap,
  EventSummary,
  FilterOptions,
  SeatHoldResponse,
  SeatReleaseResponse,
} from "./types";

export class ApiError extends Error {
  readonly status: number;
  readonly body?: ApiErrorBody;

  constructor(status: number, message: string, body?: ApiErrorBody) {
    super(message);
    this.name = "ApiError";
    this.status = status;
    this.body = body;
  }

  get isNetworkError() {
    return this.status === 0;
  }
}

async function request<T>(path: string, init?: RequestInit): Promise<{ data: T; status: number; headers: Headers }> {
  let res: Response;
  const token = getAuthToken();
  try {
    res = await fetch(`${API_URL}${path}`, {
      ...init,
      cache: "no-store",
      headers: {
        Accept: "application/json",
        ...(init?.body ? { "Content-Type": "application/json" } : {}),
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...init?.headers,
      },
    });
  } catch {
    throw new ApiError(
      0,
      API_URL.includes("localhost")
        ? "Cannot reach the StagePass API. Is the backend running on " + API_URL + "?"
        : "Cannot reach the StagePass API. If it was asleep it can take up to a minute to wake up, so please try again shortly.",
    );
  }
  const text = await res.text();
  const json = text ? safeParse(text) : undefined;
  if (res.status === 401 && token && !path.startsWith("/api/auth/")) {
    // The saved token expired or was revoked: sign out everywhere so the UI asks the user to sign in again.
    clearAuthToken();
  }
  if (!res.ok) {
    const body = json as ApiErrorBody | undefined;
    const message = body?.message ?? `Request failed with status ${res.status}`;
    throw new ApiError(res.status, message, body);
  }
  return { data: json as T, status: res.status, headers: res.headers };
}

function safeParse(text: string): unknown {
  try {
    return JSON.parse(text);
  } catch {
    return undefined;
  }
}

export const api = {
  /** Searches events. Only filters that are set are sent, e.g. /api/events?city=Mumbai&category=COMEDY */
  async listEvents(filters: EventFilters = {}): Promise<EventSummary[]> {
    const params = new URLSearchParams();
    Object.entries(filters).forEach(([key, value]) => {
      if (value !== undefined && value !== null && value !== "") params.set(key, String(value));
    });
    const qs = params.toString();
    return (await request<EventSummary[]>(`/api/events${qs ? `?${qs}` : ""}`)).data;
  },

  async filterOptions(): Promise<FilterOptions> {
    return (await request<FilterOptions>("/api/events/filters")).data;
  },

  async coupons(): Promise<Coupon[]> {
    return (await request<Coupon[]>("/api/coupons")).data;
  },

  async previewCoupon(code: string, eventId: string, seatIds: string[]): Promise<CouponPreview> {
    return (
      await request<CouponPreview>("/api/coupons/preview", {
        method: "POST",
        body: JSON.stringify({ code, eventId, seatIds }),
      })
    ).data;
  },

  async wishlist(): Promise<EventSummary[]> {
    return (await request<EventSummary[]>("/api/users/me/wishlist")).data;
  },

  async wishlistIds(): Promise<string[]> {
    return (await request<string[]>("/api/users/me/wishlist/ids")).data;
  },

  async saveEvent(eventId: string): Promise<void> {
    await request<void>(`/api/users/me/wishlist/${eventId}`, { method: "PUT" });
  },

  async unsaveEvent(eventId: string): Promise<void> {
    await request<void>(`/api/users/me/wishlist/${eventId}`, { method: "DELETE" });
  },

  async getSeatMap(eventId: string, sessionId?: string): Promise<EventSeatMap> {
    const qs = sessionId ? `?sessionId=${encodeURIComponent(sessionId)}` : "";
    return (await request<EventSeatMap>(`/api/events/${eventId}/seats${qs}`)).data;
  },

  async holdSeats(eventId: string, seatIds: string[], sessionId: string): Promise<SeatHoldResponse> {
    return (
      await request<SeatHoldResponse>(`/api/events/${eventId}/seats/hold`, {
        method: "POST",
        headers: { "X-Session-Id": sessionId },
        body: JSON.stringify({ seatIds, sessionId }),
      })
    ).data;
  },

  async releaseSeats(eventId: string, seatIds: string[], sessionId: string): Promise<SeatReleaseResponse> {
    return (
      await request<SeatReleaseResponse>(`/api/events/${eventId}/seats/release`, {
        method: "POST",
        headers: { "X-Session-Id": sessionId },
        body: JSON.stringify({ seatIds, sessionId }),
      })
    ).data;
  },

  async confirmBooking(
    payload: ConfirmBookingRequest,
    idempotencyKey: string,
  ): Promise<{ booking: BookingResponse; replayed: boolean }> {
    const { data, status } = await request<BookingResponse>("/api/bookings/confirm", {
      method: "POST",
      headers: { "Idempotency-Key": idempotencyKey },
      body: JSON.stringify(payload),
    });
    return { booking: data, replayed: status === 200 };
  },

  async getBooking(reference: string): Promise<BookingResponse> {
    return (await request<BookingResponse>(`/api/bookings/${encodeURIComponent(reference)}`)).data;
  },

  async myBookings(): Promise<BookingResponse[]> {
    return (await request<BookingResponse[]>("/api/bookings/me")).data;
  },

  async cancelBooking(reference: string): Promise<BookingResponse> {
    return (await request<BookingResponse>(`/api/bookings/${encodeURIComponent(reference)}/cancel`, { method: "POST" }))
      .data;
  },

  async signup(payload: SignupRequest): Promise<AuthResponse> {
    return (await request<AuthResponse>("/api/auth/signup", { method: "POST", body: JSON.stringify(payload) })).data;
  },

  async login(email: string, password: string): Promise<AuthResponse> {
    return (await request<AuthResponse>("/api/auth/login", { method: "POST", body: JSON.stringify({ email, password }) }))
      .data;
  },

  async me(): Promise<UserProfile> {
    return (await request<UserProfile>("/api/users/me")).data;
  },

  async updateProfile(fullName: string, phone: string): Promise<UserProfile> {
    return (await request<UserProfile>("/api/users/me", { method: "PUT", body: JSON.stringify({ fullName, phone }) })).data;
  },

  async changePassword(currentPassword: string, newPassword: string): Promise<void> {
    await request<void>("/api/users/me/password", {
      method: "PUT",
      body: JSON.stringify({ currentPassword, newPassword }),
    });
  },
};

/** Turns an API error into one readable line, including field-level validation messages. */
export function errorMessage(err: unknown, fallback = "Something went wrong. Please try again."): string {
  if (err instanceof ApiError) {
    if (err.body?.fieldErrors?.length) {
      return err.body.fieldErrors.map((f) => f.replace(/^[a-zA-Z]+: /, "")).join(". ");
    }
    return err.message || fallback;
  }
  return fallback;
}
