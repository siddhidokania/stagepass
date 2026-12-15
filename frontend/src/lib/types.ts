export type SeatTier = "VIP" | "GOLD" | "SILVER";
export type LiveSeatStatus = "AVAILABLE" | "HELD" | "BOOKED";
export type BookingStatus = "CONFIRMED" | "CANCELLED";

export interface EventSummary {
  id: string;
  title: string;
  venue: string;
  eventDate: string;
  description?: string;
  bannerGradient?: string;
  totalSeats: number;
  availableSeats: number;
  heldSeats: number;
  bookedSeats: number;
  startingPrice: number;
}

export interface SeatView {
  id: string;
  rowLabel: string;
  seatNumber: number;
  tier: SeatTier;
  price: number;
  status: LiveSeatStatus;
  heldByYou: boolean;
  expiresAt?: string;
}

export interface EventSeatMap {
  event: EventSummary;
  seats: SeatView[];
  holdTtlSeconds: number;
  serverTime: string;
}

export interface SeatHoldResponse {
  heldSeatIds: string[];
  expiresInSeconds: number;
  expiresAt: string;
}

export interface SeatReleaseResponse {
  releasedSeatIds: string[];
  notHeldBySessionSeatIds: string[];
}

export interface SeatStatusUpdate {
  seatId: string;
  status: LiveSeatStatus;
  expiresAt?: string;
}

export interface SeatUpdateMessage {
  eventId: string;
  updates: SeatStatusUpdate[];
  timestamp: string;
}

export interface BookedSeat {
  id: string;
  rowLabel: string;
  seatNumber: number;
  tier: SeatTier;
  price: number;
}

export interface BookingResponse {
  bookingId: string;
  bookingReference: string;
  status: BookingStatus;
  eventId: string;
  eventTitle: string;
  venue: string;
  eventDate: string;
  bannerGradient?: string;
  seats: BookedSeat[];
  totalAmount: number;
  currency: string;
  userName: string;
  userEmail: string;
  createdAt: string;
  cancelledAt?: string;
  cancellable: boolean;
}

export interface ConfirmBookingRequest {
  eventId: string;
  seatIds: string[];
  sessionId: string;
}

export interface UserProfile {
  id: string;
  fullName: string;
  email: string;
  phone?: string;
  memberSince: string;
}

export interface AuthResponse {
  token: string;
  tokenType: string;
  expiresAt: string;
  user: UserProfile;
}

export interface SignupRequest {
  fullName: string;
  email: string;
  password: string;
  phone?: string;
}

export interface ApiErrorBody {
  timestamp?: string;
  status: number;
  error?: string;
  message: string;
  path?: string;
  details?: Record<string, unknown>;
  fieldErrors?: string[];
}
